package com.example.softwareproject.measurement;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.catalog.CatalogImporter;
import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.catalog.ProductResponse;
import com.example.softwareproject.customer.CustomerContextQueries;
import com.example.softwareproject.customer.CustomerImporter;
import com.example.softwareproject.customer.CustomerRole;
import com.example.softwareproject.explanation.AttemptRecord;
import com.example.softwareproject.explanation.Evidence;
import com.example.softwareproject.explanation.EvidenceBuilder;
import com.example.softwareproject.explanation.Explanation;
import com.example.softwareproject.explanation.ExplanationModel;
import com.example.softwareproject.explanation.ExplanationResult;
import com.example.softwareproject.explanation.ExplanationWorkflow;
import com.example.softwareproject.explanation.ModelUnavailableException;
import com.example.softwareproject.explanation.OllamaExplanationModel;
import com.example.softwareproject.orchestration.RecommendationOrchestrator;
import com.example.softwareproject.orchestration.Recommendations;
import com.example.softwareproject.policy.Condition;
import com.example.softwareproject.policy.ConditionField;
import com.example.softwareproject.policy.ConditionGroup;
import com.example.softwareproject.policy.Policy;
import com.example.softwareproject.policy.PolicyAction;
import com.example.softwareproject.policy.PolicyStore;
import com.example.softwareproject.scheduling.Job;
import com.example.softwareproject.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The measurement harness behind docs/measurements.md. Not a test: it asserts
 * only that it measured what it claims to have measured, and it is skipped by
 * the normal build (tag "measurement"). Run it with scripts/measure.sh.
 *
 * It imports the real artifacts (4,982 products, 2,000 customers) into the
 * same PostgreSQL 16 container the integration tests use, and measures three
 * things, each selected by measure.parts:
 *
 *  latency       the orchestrator per pipeline stage, from its own stage
 *                timings, and the whole HTTP request through MockMvc;
 *                warmed, then a fixed number of measured runs.
 *  jobs          the three scheduler jobs' run times, run directly.
 *  explanations  the explanation workflow against a real local model, with
 *                temperature and seed fixed: first-attempt, retry and
 *                fallback rates, violated rules, and per-call generation time.
 *
 * Raw results go to target/measurements/, which is not committed: they hold
 * dataset identifiers and generated text. The summary numbers are what
 * docs/measurements.md reports.
 *
 * Percentiles are nearest-rank: the smallest value with at least p% of the
 * sample at or below it.
 */
@Tag("measurement")
@TestPropertySource(properties = {
        "app.catalog.fixtures=${measure.fixtures:data/artifacts}",
        "app.ollama.url=${measure.ollama.url:http://localhost:1}",
        "app.ollama.model=${measure.model:qwen2.5:3b}",
})
class MeasurementHarness extends AbstractIntegrationTest {

    private static final Path OUT = Path.of("target", "measurements");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final int LIMIT = 20;
    private static final int CATALOGUE_SIZE = 4_982;

    private final Set<String> parts = Set.of(System.getProperty("measure.parts", "").split(","));

    @Autowired private CatalogImporter catalogImporter;
    @Autowired private CustomerImporter customerImporter;
    @Autowired private RecommendationOrchestrator orchestrator;
    @Autowired private PolicyStore policies;
    @Autowired private CatalogQueries catalogue;
    @Autowired private CustomerContextQueries customers;
    @Autowired private List<Job> jobs;
    @Autowired private JwtService jwt;
    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void importRealData() {
        Path fixtures = Path.of(System.getProperty("measure.fixtures", "data/artifacts"));
        Integer products = jdbc.queryForObject("SELECT count(*) FROM product", Integer.class);
        if (products == null || products != CATALOGUE_SIZE || catalogImporter.vectorsOrNull() == null) {
            catalogImporter.importFrom(fixtures);
            customerImporter.importFrom(fixtures);
        }
        assertEquals(CATALOGUE_SIZE, jdbc.queryForObject("SELECT count(*) FROM product", Integer.class),
                "the measurement is of the real catalogue or it is of nothing");
        // measure.policies=none measures the same requests with the policy
        // engine given nothing to do, so its cost is a difference between two
        // measured runs rather than an assumption.
        jdbc.update("DELETE FROM policy");
        if (!"none".equals(System.getProperty("measure.policies", "representative"))) {
            installRepresentativePolicies();
        }
    }

    // ---------------------------------------------------------------- latency

    @Test
    void latency() throws Exception {
        assumeTrue(parts.contains("latency"));
        int warmup = Integer.getInteger("measure.warmup", 200);
        int runs = Integer.getInteger("measure.runs", 1_000);
        List<UUID> ids = importedCustomers();

        for (int i = 0; i < warmup; i++) {
            orchestrator.recommend(ids.get(i % ids.size()), LIMIT);
        }
        Map<String, List<Double>> stages = new LinkedHashMap<>();
        List<Double> total = new ArrayList<>();
        for (int i = 0; i < runs; i++) {
            long started = System.nanoTime();
            Recommendations result = orchestrator.recommend(ids.get(i % ids.size()), LIMIT);
            total.add(ms(System.nanoTime() - started));
            result.stageNanos().forEach((stage, nanos) ->
                    stages.computeIfAbsent(stage, key -> new ArrayList<>()).add(ms(nanos)));
            assertEquals(LIMIT, result.products().size());
        }

        List<String> tokens = ids.stream().map(id -> jwt.issue(id, CustomerRole.CUSTOMER)).toList();
        for (int i = 0; i < warmup; i++) {
            request(tokens.get(i % tokens.size()));
        }
        List<Double> http = new ArrayList<>();
        for (int i = 0; i < runs; i++) {
            long started = System.nanoTime();
            request(tokens.get(i % tokens.size()));
            http.add(ms(System.nanoTime() - started));
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("conditions", Map.of(
                "warmup_runs_discarded", warmup, "measured_runs", runs, "limit", LIMIT,
                "distinct_customers", Math.min(runs, ids.size()),
                "policies_enabled", policies.loadEnabled().policies().size()));
        Map<String, Object> perStage = new LinkedHashMap<>();
        stages.forEach((stage, values) -> perStage.put(stage, stats(values)));
        report.put("orchestrator_stages_ms", perStage);
        report.put("orchestrator_total_ms", stats(total));
        report.put("http_request_ms", stats(http));
        write("latency-" + System.getProperty("measure.policies", "representative"), report);
    }

    private void request(String token) throws Exception {
        int status = mockMvc.perform(get("/api/recommendations?limit=" + LIMIT)
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus();
        assertEquals(200, status);
    }

    // ------------------------------------------------------------------- jobs

    @Test
    void jobs() throws Exception {
        assumeTrue(parts.contains("jobs"));
        int rounds = Integer.getInteger("measure.job.rounds", 10);
        Map<String, Job> byName = new HashMap<>();
        jobs.forEach(job -> byName.put(job.name(), job));
        List<String> order = List.of("CATALOGUE_IMPORT", "CUSTOMER_IMPORT", "PROFILE_RECONCILIATION");

        Map<String, List<Double>> times = new LinkedHashMap<>();
        Map<String, Integer> items = new LinkedHashMap<>();
        for (int round = 0; round < rounds; round++) {
            for (String name : order) {
                long started = System.nanoTime();
                int processed = byName.get(name).run();
                times.computeIfAbsent(name, key -> new ArrayList<>()).add(ms(System.nanoTime() - started));
                items.put(name, processed);
            }
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("conditions", Map.of("rounds", rounds, "order", order,
                "note", "each job's run() called directly; round 1 includes JVM warm-up"));
        Map<String, Object> perJob = new LinkedHashMap<>();
        times.forEach((name, values) -> {
            Map<String, Object> entry = new LinkedHashMap<>(stats(values));
            entry.put("runs_ms_in_order", values);
            entry.put("items_processed", items.get(name));
            perJob.put(name, entry);
        });
        report.put("jobs", perJob);
        write("jobs", report);
    }

    // ----------------------------------------------------------- explanations

    @Test
    void explanations() throws Exception {
        assumeTrue(parts.contains("explanations"));
        String url = System.getProperty("measure.ollama.url", "http://localhost:11434");
        String modelName = System.getProperty("measure.model", "qwen2.5:3b");
        int seed = Integer.getInteger("measure.seed", 42);
        int sample = Integer.getInteger("measure.explanation.customers", 20);

        TimedModel model = new TimedModel(new OllamaExplanationModel(
                url, modelName, seed, Duration.ofSeconds(5), Duration.ofMinutes(30)));
        List<AttemptRecord> attempts = new ArrayList<>();
        ExplanationWorkflow workflow = new ExplanationWorkflow(model, attempts::add);

        List<Map<String, Object>> explanations = new ArrayList<>();
        Instant started = Instant.now();
        List<UUID> ids = importedCustomers().subList(0, sample);
        for (UUID id : ids) {
            List<String> products = orchestrator.recommend(id, LIMIT).products();
            ExplanationResult result = workflow.explain(id, evidence(id, products));
            for (Explanation explanation : result.explanations()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("customer", id.toString());
                row.put("product", explanation.productId());
                row.put("source", explanation.source().name());
                row.put("attempts", explanation.attempts());
                row.put("text", explanation.text());
                explanations.add(row);
            }
            System.out.printf("measured customer %d of %d%n", explanations.size() / LIMIT, sample);
        }

        int n = explanations.size();
        long firstAttempt = explanations.stream()
                .filter(row -> row.get("source").equals("GENERATED") && (int) row.get("attempts") == 1).count();
        long afterRetry = explanations.stream()
                .filter(row -> row.get("source").equals("GENERATED") && (int) row.get("attempts") > 1).count();
        long template = explanations.stream().filter(row -> row.get("source").equals("TEMPLATE")).count();

        Map<String, Long> outcomesByAttempt = new TreeMap<>();
        Map<Integer, Long> rules = new TreeMap<>();
        for (AttemptRecord attempt : attempts) {
            outcomesByAttempt.merge("attempt " + attempt.attempt() + " " + attempt.outcome(), 1L, Long::sum);
            for (Integer rule : attempt.violations()) {
                rules.merge(rule, 1L, Long::sum);
            }
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("conditions", Map.of(
                "model", modelName, "temperature", 0, "seed", seed,
                "customers", sample, "products_per_customer", LIMIT, "explanations", n,
                "customer_selection", "first imported customers by source id, no randomness",
                "wall_clock_minutes", Duration.between(started, Instant.now()).toMinutes()));
        report.put("rates", Map.of(
                "valid_first_attempt", ratio(firstAttempt, n),
                "valid_after_retry", ratio(afterRetry, n),
                "template_fallback", ratio(template, n),
                "counts", Map.of("first_attempt", firstAttempt, "after_retry", afterRetry, "template", template)));
        report.put("attempt_outcomes", outcomesByAttempt);
        report.put("violations_by_rule", rules);
        report.put("model_calls", model.summary());
        report.put("explanations", explanations);
        write("explanations", report);
    }

    private List<Evidence> evidence(UUID customerId, List<String> productIds) {
        List<ProductResponse> recommended = catalogue.byIds(productIds);
        List<String> history = customers.purchaseHistory(customerId);
        Map<String, ProductResponse> purchased = new HashMap<>();
        catalogue.byIds(List.copyOf(new LinkedHashSet<>(history)))
                .forEach(product -> purchased.put(product.id(), product));
        return EvidenceBuilder.build(recommended,
                history.stream().map(purchased::get).filter(Objects::nonNull).toList());
    }

    /** Times every call to the real model, and how many products it asked about. */
    private static final class TimedModel implements ExplanationModel {

        private final ExplanationModel model;
        private final List<Map<String, Object>> calls = new ArrayList<>();

        TimedModel(ExplanationModel model) {
            this.model = model;
        }

        @Override
        public String name() {
            return model.name();
        }

        @Override
        public String generate(String prompt) throws ModelUnavailableException {
            int products = prompt.split("\\(rank ", -1).length - 1;
            long started = System.nanoTime();
            boolean answered = false;
            try {
                String text = model.generate(prompt);
                answered = true;
                return text;
            } finally {
                calls.add(Map.of("products", products, "ms", ms(System.nanoTime() - started),
                        "answered", answered));
            }
        }

        Map<String, Object> summary() {
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("all", stats(values(call -> true)));
            summary.put("batch_of_" + LIMIT, stats(values(call -> (int) call.get("products") == LIMIT)));
            summary.put("smaller_batches", stats(values(call -> {
                int products = (int) call.get("products");
                return products > 1 && products < LIMIT;
            })));
            summary.put("single_product", stats(values(call -> (int) call.get("products") == 1)));
            summary.put("unanswered", calls.stream().filter(call -> !(boolean) call.get("answered")).count());
            summary.put("calls_in_order", calls);
            return summary;
        }

        private List<Double> values(java.util.function.Predicate<Map<String, Object>> filter) {
            return calls.stream().filter(filter).map(call -> (double) call.get("ms")).toList();
        }
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Three enabled policies, one per scope that runs on a request: without
     * them the policy stages would be measured doing nothing.
     */
    private void installRepresentativePolicies() {
        policies.save(new Policy("no-repurchase", "never recommend what was bought",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 1, true,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_PURCHASED_BY_USER,
                        Condition.Operator.EQ, true)),
                PolicyAction.exclude()));
        policies.save(new Policy("boost-upper-body", "boost upper-body garments",
                Policy.Scope.CANDIDATE, Policy.Type.SOFT, 10, true,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_GROUP,
                        Condition.Operator.EQ, "Garment Upper body")),
                PolicyAction.boost(0.1)));
        policies.save(new Policy("three-per-group", "at most three per product group",
                Policy.Scope.POST_RANKING, Policy.Type.HARD, 20, true,
                ConditionGroup.all(new Condition(ConditionField.CONTEXT_REQUEST_TYPE,
                        Condition.Operator.EQ, "HOMEPAGE")),
                new PolicyAction.CapPerCategory(3)));
        assertEquals(3, policies.loadEnabled().policies().size());
    }

    private List<UUID> importedCustomers() {
        return jdbc.queryForList("""
                SELECT id FROM customer WHERE source_customer_id IS NOT NULL
                ORDER BY source_customer_id
                """, UUID.class);
    }

    static Map<String, Object> stats(List<Double> values) {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("n", values.size());
        if (values.isEmpty()) {
            return stats;
        }
        List<Double> sorted = values.stream().sorted().toList();
        stats.put("min", round(sorted.getFirst()));
        stats.put("p50", round(percentile(sorted, 50)));
        stats.put("p95", round(percentile(sorted, 95)));
        stats.put("p99", round(percentile(sorted, 99)));
        stats.put("max", round(sorted.getLast()));
        return stats;
    }

    /** Nearest rank. */
    static double percentile(List<Double> sorted, double p) {
        int rank = (int) Math.ceil(p / 100.0 * sorted.size());
        return sorted.get(Math.max(0, rank - 1));
    }

    private static double ms(long nanos) {
        return nanos / 1_000_000.0;
    }

    private static double round(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    private static double ratio(long part, int whole) {
        return whole == 0 ? 0 : Math.round(10_000.0 * part / whole) / 10_000.0;
    }

    private static void write(String part, Map<String, Object> report) throws IOException {
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve(part + ".json"),
                JSON.writerWithDefaultPrettyPrinter().writeValueAsString(report));
    }
}
