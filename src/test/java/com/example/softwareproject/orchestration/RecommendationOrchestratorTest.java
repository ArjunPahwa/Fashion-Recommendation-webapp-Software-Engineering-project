package com.example.softwareproject.orchestration;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.catalog.CatalogImporter;
import com.example.softwareproject.policy.Candidate;
import com.example.softwareproject.policy.PostRankingEvaluation;
import com.example.softwareproject.policy.PolicyApplication;
import com.example.softwareproject.policy.Policy;
import com.example.softwareproject.policy.PolicyAction;
import com.example.softwareproject.policy.PolicyStore;
import com.example.softwareproject.policy.Condition;
import com.example.softwareproject.policy.ConditionField;
import com.example.softwareproject.policy.ConditionGroup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import com.example.softwareproject.customer.CustomerContextQueries;
import com.example.softwareproject.catalog.CatalogQueries;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The orchestrator: sources in, a ranked list out, and the degradation
 * visible when something is missing.
 *
 * This is the test that proves the project's claim. `enablingAPolicyChangesTheResult`
 * enables a policy and the list changes with no restart and no code change —
 * which is the exit criterion for the whole contribution.
 *
 * Stories S-19, S-20.
 */
class RecommendationOrchestratorTest extends AbstractIntegrationTest {

    private static final Path FIXTURES = Path.of("target", "test-fixtures");
    private static final int DIMENSIONS = 768;
    private static final int PRODUCTS = 10;
    private static final UUID CUSTOMER = UUID.fromString("33333333-3333-3333-3333-333333333333");

    @Autowired
    private RecommendationOrchestrator orchestrator;

    @Autowired
    private CatalogImporter catalogImporter;

    @Autowired
    private PolicyStore policies;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void seed() throws IOException {
        jdbc.update("DELETE FROM policy");
        jdbc.update("DELETE FROM bpr_candidate");
        jdbc.update("DELETE FROM interaction");
        jdbc.update("DELETE FROM customer_profile");
        jdbc.update("DELETE FROM customer WHERE id = ?", CUSTOMER);
        jdbc.update("DELETE FROM product");

        Files.createDirectories(FIXTURES);
        writeCatalogue();
        catalogImporter.importFrom(FIXTURES);

        jdbc.update("""
                INSERT INTO customer (id, email, password_hash, role)
                VALUES (?, 'orchestration@example.invalid', 'unusable', 'CUSTOMER')
                """, CUSTOMER);
    }

    // ------------------------------------------------------------ the basics

    @Test
    @DisplayName("A customer with no history still gets recommendations")
    void coldStartStillReturnsSomething() {
        // No profile, so the visual source is empty. No BPR rows, so that is
        // empty too. Popularity carries the request on its own, with no
        // branch anywhere testing whether this customer is new.
        Recommendations result = orchestrator.recommend(CUSTOMER, 10);

        assertFalse(result.products().isEmpty());
        assertEquals(List.of(Candidate.Source.POPULARITY), result.sourcesUsed());
        assertTrue(result.degraded(), "two of three sources returned nothing");
    }

    @Test
    @DisplayName("The most purchased product leads when popularity is the only source")
    void popularityOrdersTheResult() {
        assertEquals("p-high", orchestrator.recommend(CUSTOMER, 10).products().get(0));
    }

    @Test
    @DisplayName("The limit is respected")
    void limitIsRespected() {
        assertEquals(2, orchestrator.recommend(CUSTOMER, 2).products().size());
    }

    @Test
    @DisplayName("An empty catalogue gives an empty list, not an exception")
    void emptyCatalogueIsNotAnError() {
        // A degraded recommender is not a broken service. Returning an error
        // here would hide the cause and make a working fallback look like a
        // crash.
        jdbc.update("DELETE FROM product");

        Recommendations result = orchestrator.recommend(CUSTOMER, 10);

        assertTrue(result.products().isEmpty());
        assertTrue(result.degraded());
        assertEquals("NO_CANDIDATES", result.reason());
    }

    // -------------------------------------------------- the point of it all

    @Test
    @DisplayName("Enabling a policy changes the result, with no code change and no restart")
    void enablingAPolicyChangesTheResult() {
        List<String> before = orchestrator.recommend(CUSTOMER, 10).products();
        assertTrue(before.contains("p-high"));

        policies.save(new Policy("no-upper-body", "Exclude upper body",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, true,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_GROUP,
                        Condition.Operator.EQ, "Garment Upper body")),
                PolicyAction.exclude()));

        List<String> after = orchestrator.recommend(CUSTOMER, 10).products();

        assertFalse(after.contains("p-high"), "the excluded product must be gone");
        assertTrue(after.contains("p-low"), "everything else must remain");
    }

    @Test
    @DisplayName("A disabled policy has no effect")
    void disabledPolicyDoesNothing() {
        policies.save(new Policy("not-yet", "Exclude upper body",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, false,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_GROUP,
                        Condition.Operator.EQ, "Garment Upper body")),
                PolicyAction.exclude()));

        assertTrue(orchestrator.recommend(CUSTOMER, 10).products().contains("p-high"));
    }

    @Test
    @DisplayName("A soft policy reorders without removing")
    void softPolicyReorders() {
        List<String> before = orchestrator.recommend(CUSTOMER, 20).products();
        assertEquals("p-low", before.get(before.size() - 1), "p-low starts last");

        policies.save(boostLowerBody("favour-lower", 0.2));

        List<String> after = orchestrator.recommend(CUSTOMER, 20).products();

        assertTrue(after.indexOf("p-low") < before.indexOf("p-low"),
                "the boosted product must rise: " + after);
        assertTrue(after.indexOf("p-low") < after.indexOf("p-mid"),
                "a boost at the cap clears a product one rank above it: " + after);
        assertEquals(before.size(), after.size(), "a soft policy removes nothing");
        assertTrue(after.contains("p-high"), "a soft policy removes nothing");
    }

    @Test
    @DisplayName("A boost above the cap is clamped, so a soft policy cannot dictate the order")
    void boostAboveTheCapIsClamped() {
        // Two magnitudes, both above ADJUSTMENT_CAP, must produce the same
        // list. That is the whole observable content of the clamp: beyond the
        // cap, a larger number buys nothing.
        policies.save(boostLowerBody("favour-lower", RecommendationOrchestrator.ADJUSTMENT_CAP * 2));
        List<String> doubled = orchestrator.recommend(CUSTOMER, 20).products();

        jdbc.update("DELETE FROM policy");
        policies.save(boostLowerBody("favour-lower", 1.0));
        List<String> maximal = orchestrator.recommend(CUSTOMER, 20).products();

        assertEquals(doubled, maximal, "past the cap the magnitude stops mattering");
        assertEquals("p-high", maximal.get(0),
                "the most popular product still leads: a soft policy adjusts relevance, "
                        + "it does not replace it");
    }

    private Policy boostLowerBody(String id, double magnitude) {
        return new Policy(id, "Favour lower body",
                Policy.Scope.CANDIDATE, Policy.Type.SOFT, 10, true,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_GROUP,
                        Condition.Operator.EQ, "Garment Lower body")),
                PolicyAction.boost(magnitude));
    }

    @Test
    @DisplayName("Every policy effect is attributed")
    void effectsAreAttributed() {
        policies.save(new Policy("no-upper-body", "Exclude upper body",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, true,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_GROUP,
                        Condition.Operator.EQ, "Garment Upper body")),
                PolicyAction.exclude()));

        Recommendations result = orchestrator.recommend(CUSTOMER, 10);

        assertTrue(result.applications().stream()
                        .anyMatch(a -> a.policyId().equals("no-upper-body")
                                && a.productId().equals("p-high")),
                result.applications().toString());
    }

    // ------------------------------------------------------- source selection

    @Test
    @DisplayName("A pre-retrieval policy removes a source, and the response says so")
    void preRetrievalPolicyDisablesASource() {
        policies.save(new Policy("no-popularity", "Turn popularity off",
                Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD, 10, true,
                ConditionGroup.all(new Condition(ConditionField.USER_INTERACTION_COUNT,
                        Condition.Operator.GTE, 0)),
                PolicyAction.disableSource(List.of(Candidate.Source.POPULARITY))));

        Recommendations result = orchestrator.recommend(CUSTOMER, 10);

        assertTrue(result.products().isEmpty(),
                "every source is now either disabled or empty");
        assertTrue(result.degraded());
        assertFalse(result.sourcesUsed().contains(Candidate.Source.POPULARITY));
    }

    // ------------------------------------------------- source failure (defect 22)

    @Test
    @DisplayName("A source that throws is recorded and left out; the others still fuse")
    void singleSourceFailure() {
        Recommendations result = with(throwing(Candidate.Source.VISUAL)).recommend(CUSTOMER, 5);

        assertFalse(result.products().isEmpty(), "popularity still carries the request");
        assertEquals(List.of(Candidate.Source.VISUAL), result.sourcesFailed());
        assertTrue(result.degraded());
        assertEquals("SOURCE_FAILED", result.reason());
    }

    @Test
    @DisplayName("A source over its time limit is abandoned, not waited for")
    void perSourceTimeout() {
        RecommendationOrchestrator orchestrator = with(hanging(Candidate.Source.BPR));

        long started = System.nanoTime();
        Recommendations result = orchestrator.recommend(CUSTOMER, 5);
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;

        assertTrue(elapsedMs < 2_000, "the request must not wait for the hung source, took " + elapsedMs + " ms");
        assertEquals(List.of(Candidate.Source.BPR), result.sourcesFailed());
        assertFalse(result.products().isEmpty());
        assertEquals("SOURCE_FAILED", result.reason());
    }

    @Test
    @DisplayName("Every source failing gives an empty list with the reason, not an exception")
    void totalFailure() {
        Recommendations result = new RecommendationOrchestrator(
                List.of(throwing(Candidate.Source.POPULARITY), throwing(Candidate.Source.VISUAL),
                        throwing(Candidate.Source.BPR)),
                policies, customers, catalogue, catalogImporter, Duration.ofMillis(100), Duration.ofMillis(150))
                .recommend(CUSTOMER, 5);

        assertTrue(result.products().isEmpty());
        assertEquals(3, result.sourcesFailed().size());
        assertTrue(result.degraded());
        assertEquals("NO_CANDIDATES", result.reason());
    }

    @Test
    @DisplayName("Sources are called concurrently: three slow sources cost one, not three")
    void sourcesRunConcurrently() {
        RecommendationOrchestrator orchestrator = new RecommendationOrchestrator(
                List.of(slow(Candidate.Source.POPULARITY), slow(Candidate.Source.VISUAL), slow(Candidate.Source.BPR)),
                policies, customers, catalogue, catalogImporter, Duration.ofMillis(400), Duration.ofMillis(500));
        orchestrator.recommend(CUSTOMER, 5);

        long started = System.nanoTime();
        Recommendations result = orchestrator.recommend(CUSTOMER, 5);
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;

        assertEquals(List.of(), result.sourcesFailed());
        assertTrue(elapsedMs < 2 * SLOW_MS, "three sources of " + SLOW_MS + " ms each took " + elapsedMs
                + " ms; called one after another they would take at least " + 3 * SLOW_MS);
    }

    // ------------------------------------------------------- stage timings

    @Test
    @DisplayName("Every pipeline stage is timed, in pipeline order")
    void stagesAreTimed() {
        // CLAUDE.md section 7 asks for latency per pipeline stage. Timed
        // inside the orchestrator, so the measurement is of the code a request
        // runs rather than of a harness's copy of it.
        Recommendations result = orchestrator.recommend(CUSTOMER, 5);

        Map<String, Long> stages = result.stageNanos();
        assertEquals(List.of("context", "source_selection", "fusion", "candidates",
                        "policy_evaluation", "post_ranking"),
                stages.keySet().stream().filter(stage -> !stage.startsWith("retrieval.")).toList());
        for (Candidate.Source source : result.sourcesUsed()) {
            assertTrue(stages.containsKey("retrieval." + source), stages.toString());
        }
        for (Candidate.Source source : result.sourcesEmpty()) {
            assertTrue(stages.containsKey("retrieval." + source), stages.toString());
        }
        assertTrue(stages.values().stream().allMatch(nanos -> nanos >= 0), stages.toString());
    }

    // ----------------------------------------------------- the post-ranking cap

    @Test
    @DisplayName("A cap diversifies the result without returning fewer products")
    void capDiversifiesTheResult() {
        // Popularity alone fills the page with socks, because seven of the ten
        // products are socks and socks sell. That is a correct ranking and a
        // poor recommendation, which is what a diversity cap is for.
        assertEquals(List.of("p-high", "f-01", "f-02", "f-03", "f-04"),
                orchestrator.recommend(CUSTOMER, 5).products(),
                "popularity alone");

        policies.save(cap("two-per-group", 10, 2));

        assertEquals(List.of("p-high", "f-01", "f-02", "p-mid", "p-low"),
                orchestrator.recommend(CUSTOMER, 5).products(),
                "two socks, then the other groups get a place");
    }

    @Test
    @DisplayName("A product the cap passed over is attributed")
    void cappedProductsAreAttributed() {
        policies.save(cap("two-per-group", 10, 2));

        List<PolicyApplication> applications =
                orchestrator.recommend(CUSTOMER, 5).applications();

        assertTrue(applications.stream().anyMatch(application ->
                        application.effect() == PolicyApplication.Effect.CAPPED
                                && application.productId().equals("f-03")
                                && application.policyId().equals("two-per-group")),
                "f-03 lost its place to the cap and must say so: " + applications);
    }

    @Test
    @DisplayName("A second cap is reported as overridden rather than silently ignored")
    void secondCapIsReportedAsOverridden() {
        // Two caps are a configuration mistake. The engine picks one
        // deterministically; the point of this test is that the administrator
        // is told which one it dropped, instead of watching a rule do nothing.
        policies.save(cap("loose", 10, 2));
        policies.save(cap("strict", 20, 1));

        Recommendations result = orchestrator.recommend(CUSTOMER, 5);

        assertEquals(List.of("p-high", "f-01", "f-02", "p-mid", "p-low"), result.products(),
                "the cap of two won, being first in (priority, id) order");
        assertEquals(List.of(new PostRankingEvaluation.CapOverride("strict", 1)),
                result.overrides());
    }

    private Policy cap(String id, int priority, int limit) {
        return new Policy(id, "at most " + limit + " per group",
                Policy.Scope.POST_RANKING, Policy.Type.HARD, priority, true,
                ConditionGroup.all(new Condition(ConditionField.CONTEXT_REQUEST_TYPE,
                        Condition.Operator.EQ, "HOMEPAGE")),
                new PolicyAction.CapPerCategory(limit));
    }

    // ------------------------------------------------------------ fake sources

    private static final long SLOW_MS = 150;

    @Autowired
    private List<CandidateSource> realSources;

    @Autowired
    private CustomerContextQueries customers;

    @Autowired
    private CatalogQueries catalogue;

    /** The real sources, with one replaced, and short time limits. */
    private RecommendationOrchestrator with(CandidateSource replacement) {
        List<CandidateSource> sources = new java.util.ArrayList<>();
        for (CandidateSource source : realSources) {
            sources.add(source.source() == replacement.source() ? replacement : source);
        }
        return new RecommendationOrchestrator(sources, policies, customers, catalogue, catalogImporter,
                Duration.ofMillis(100), Duration.ofMillis(150));
    }

    private static CandidateSource throwing(Candidate.Source which) {
        return source(which, () -> {
            throw new IllegalStateException(which + " is down");
        });
    }

    /** Ignores interruption, as a stuck database call would. */
    private static CandidateSource hanging(Candidate.Source which) {
        return source(which, () -> {
            long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < until) {
                Thread.onSpinWait();
            }
            return List.of();
        });
    }

    private static CandidateSource slow(Candidate.Source which) {
        return source(which, () -> {
            try {
                Thread.sleep(SLOW_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return List.of(new SourceCandidate("p-high", 1, 1.0));
        });
    }

    private static CandidateSource source(Candidate.Source which,
                                          java.util.function.Supplier<List<SourceCandidate>> work) {
        return new CandidateSource() {
            @Override
            public Candidate.Source source() {
                return which;
            }

            @Override
            public List<SourceCandidate> retrieve(RetrievalRequest request) {
                return work.get();
            }
        };
    }

    // ---------------------------------------------------------------- fixture

    /**
     * Ten products, because the pool size decides whether a capped boost is
     * observable at all. Rank fusion scores by rank and rescales to [0,1], so
     * with three products the gap between neighbours is 0.49 and nothing
     * below the cap can move; with ten it is around 0.1 and a boost at the
     * cap crosses one or two places. The fixture size is part of what this
     * test asserts, not an arbitrary number.
     *
     * p-high is the only upper-body product and p-low the only lower-body
     * one, so the policies in these tests each match exactly one product.
     */
    private void writeCatalogue() throws IOException {
        StringBuilder catalogue = new StringBuilder();
        catalogue.append(product("p-high", "Top", "Vest top", "Garment Upper body", 100));
        for (int i = 1; i <= 7; i++) {
            catalogue.append(product("f-%02d".formatted(i), "Filler " + i, "Socks",
                    "Socks & Tights", 100 - (i * 10)));
        }
        catalogue.append(product("p-mid", "Scarf", "Scarf", "Accessories", 20));
        catalogue.append(product("p-low", "Shorts", "Shorts", "Garment Lower body", 5));

        Files.writeString(FIXTURES.resolve("products.jsonl"), catalogue.toString(),
                StandardCharsets.UTF_8);

        ByteBuffer buffer = ByteBuffer.allocate(PRODUCTS * DIMENSIONS * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < PRODUCTS; row++) {
            for (int d = 0; d < DIMENSIONS; d++) {
                buffer.putFloat(d == row ? 1.0f : 0.0f);
            }
        }
        Files.write(FIXTURES.resolve("product_vectors.bin"), buffer.array());
    }

    private String product(String id, String name, String type, String group, int purchases) {
        return """
                {"id":"%s","name":"%s","product_type":"%s","product_group":"%s",\
                "colour_group":"Black","department":"Jersey Basic",\
                "detail_description":"A product.","purchase_count":%d}
                """.formatted(id, name, type, group, purchases);
    }
}
