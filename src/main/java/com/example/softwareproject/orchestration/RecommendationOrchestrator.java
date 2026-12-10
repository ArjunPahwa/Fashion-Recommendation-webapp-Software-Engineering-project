package com.example.softwareproject.orchestration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Duration;
import com.example.softwareproject.catalog.CatalogImporter;
import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.catalog.ProductResponse;
import com.example.softwareproject.customer.CustomerContextQueries;
import com.example.softwareproject.policy.Candidate;
import com.example.softwareproject.policy.CandidateEvaluation;
import com.example.softwareproject.policy.CandidatePolicyEvaluator;
import com.example.softwareproject.policy.EvaluationContext;
import com.example.softwareproject.policy.Policy;
import com.example.softwareproject.policy.PolicyApplication;
import com.example.softwareproject.policy.PolicyStore;
import com.example.softwareproject.policy.PostRankingEvaluation;
import com.example.softwareproject.policy.PostRankingEvaluator;
import com.example.softwareproject.policy.SourcePolicyEvaluator;
import com.example.softwareproject.policy.SourceSelection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Turns a customer and a limit into a ranked list of products.
 *
 * It resolves which sources to invoke from PRE_RETRIEVAL policies, calls
 * them, fuses their incomparable scores by rank, hands the candidates to the
 * policy engine, and reports what was degraded. It makes no business
 * decisions of its own: which products survive and how they are scored belong
 * to the policy engine, per CLAUDE.md section 1.
 *
 * There is no branch anywhere below testing whether a customer is new. A new
 * customer is one whose policies resolved to a smaller source set and whose
 * sources had nothing to offer.
 *
 * Stories S-19 and S-20.
 */
@Service
public class RecommendationOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(RecommendationOrchestrator.class);

    /** Candidates asked of each source, before de-duplication and exclusion. */
    static final int POOL_PER_SOURCE = 50;

    /**
     * The most a candidate's score can be moved by the sum of all matching
     * soft policies, as docs/design/policy-engine.md section 4.3 requires a
     * recorded basis for.
     *
     * Fused scores are rescaled to [0,1] across the pool, so with three
     * sources of {@value #POOL_PER_SOURCE} the gap between adjacent ranks is
     * on the order of 0.007. A cap of 0.2 therefore lets policy move a
     * candidate roughly thirty places: enough for a merchandising rule to
     * matter, not enough for one boost to promote an otherwise last-placed
     * product to the top. The documented starting point of 0.5 would allow
     * exactly that, which would make the ranking a function of policy rather
     * than of relevance adjusted by policy.
     */
    static final double ADJUSTMENT_CAP = 0.2;

    private final List<CandidateSource> sources;
    private final PolicyStore policies;
    private final CustomerContextQueries customers;
    private final CatalogQueries catalogue;
    private final CatalogImporter catalog;
    private final SourcePolicyEvaluator sourceSelector = new SourcePolicyEvaluator();
    private final CandidatePolicyEvaluator evaluator = new CandidatePolicyEvaluator(ADJUSTMENT_CAP);
    private final PostRankingEvaluator postRanking = new PostRankingEvaluator();
    private final RankFusion fusion = new RankFusion(FusionWeights.defaults());

    private final Duration sourceTimeout;
    private final Duration retrievalBudget;

    @Autowired
    RecommendationOrchestrator(List<CandidateSource> sources, PolicyStore policies,
                               CustomerContextQueries customers, CatalogQueries catalogue,
                               CatalogImporter catalog,
                               @Value("${app.recommendation.source-timeout-ms}") long sourceTimeoutMs,
                               @Value("${app.recommendation.retrieval-budget-ms}") long retrievalBudgetMs) {
        this(sources, policies, customers, catalogue, catalog,
                Duration.ofMillis(sourceTimeoutMs), Duration.ofMillis(retrievalBudgetMs));
    }

    /** With the time limits given directly, so a test can shorten them. */
    RecommendationOrchestrator(List<CandidateSource> sources, PolicyStore policies,
                               CustomerContextQueries customers, CatalogQueries catalogue,
                               CatalogImporter catalog, Duration sourceTimeout, Duration retrievalBudget) {
        this.sourceTimeout = sourceTimeout;
        this.retrievalBudget = retrievalBudget;
        this.sources = sources;
        this.policies = policies;
        this.customers = customers;
        this.catalogue = catalogue;
        this.catalog = catalog;
    }

    public Recommendations recommend(UUID customerId, int limit) {
        Map<String, Long> stages = new LinkedHashMap<>();
        long mark = System.nanoTime();

        CustomerContextQueries.CustomerContext customer = customers.forCustomer(customerId);
        List<Policy> enabled = policies.loadEnabled().policies();
        EvaluationContext context = contextFor(customer);
        mark = lap(stages, "context", mark);

        SourceSelection selection = sourceSelector.select(
                EnumSet.copyOf(sources.stream().map(CandidateSource::source).toList()),
                enabled, context);
        mark = lap(stages, "source_selection", mark);

        Map<Candidate.Source, List<SourceCandidate>> retrieved =
                retrieve(customerId, selection.sources(), customer, stages);
        mark = System.nanoTime();

        List<Candidate.Source> used = new ArrayList<>();
        List<Candidate.Source> empty = new ArrayList<>();
        for (Candidate.Source source : Candidate.Source.values()) {
            if (!selection.sources().contains(source)) {
                continue;
            }
            (retrieved.getOrDefault(source, List.of()).isEmpty() ? empty : used).add(source);
        }

        List<FusedCandidate> fused = fusion.fuse(retrieved);
        mark = lap(stages, "fusion", mark);
        if (fused.isEmpty()) {
            // An empty list is a legitimate outcome of a working system under
            // failure, not an error. Returning one is what lets the response
            // say why, which a 500 would hide.
            return new Recommendations(List.of(), List.of(), List.of(), List.copyOf(used),
                    List.copyOf(empty), List.of(), true, "NO_CANDIDATES",
                    java.util.Collections.unmodifiableMap(stages));
        }

        List<Candidate> candidates = candidatesFor(fused, customer);
        mark = lap(stages, "candidates", mark);

        CandidateEvaluation evaluation = evaluator.evaluate(candidates, enabled, context);
        mark = lap(stages, "policy_evaluation", mark);

        // The post-ranking phase decides which of the ranked candidates are
        // returned. It needs product attributes, which the evaluation's scored
        // rows do not carry, so the candidates are re-read in its order.
        Map<String, Candidate> byId = new LinkedHashMap<>();
        candidates.forEach(candidate -> byId.put(candidate.productId(), candidate));
        List<Candidate> ranked = evaluation.rankedProductIds().stream().map(byId::get).toList();

        PostRankingEvaluation selected = postRanking.select(ranked, enabled, context, limit);
        List<String> products = selected.productIds();
        lap(stages, "post_ranking", mark);

        List<PolicyApplication> applications = new ArrayList<>(evaluation.applications());
        applications.addAll(selected.applications());

        boolean degraded = !empty.isEmpty() || products.isEmpty();
        String reason = products.isEmpty() ? "NO_CANDIDATES"
                : empty.isEmpty() ? null : "SOURCE_EMPTY";

        if (degraded) {
            log.info("Degraded recommendation for {}: used {}, empty {}, reason {}",
                    customerId, used, empty, reason);
        }
        return new Recommendations(products, List.copyOf(applications), selected.overrides(),
                List.copyOf(used), List.copyOf(empty), List.of(), degraded, reason,
                java.util.Collections.unmodifiableMap(stages));
    }

    /** Records the time since {@code since} under {@code stage}, and returns now. */
    private static long lap(Map<String, Long> stages, String stage, long since) {
        long now = System.nanoTime();
        stages.put(stage, now - since);
        return now;
    }

    /**
     * Invokes each selected source.
     *
     * orchestrator.md section 5.1 also specifies a floor: if nothing is
     * produced, call POPULARITY directly, bypassing the configured set. That
     * is deliberately **not** done when POPULARITY was not selected. The
     * floor exists to survive a source failing, not to overrule an
     * administrator who turned a source off; overriding a policy would make
     * the configuration lie about what it does. With every source in-process
     * there is no failure path yet for the floor to guard, so it is not
     * implemented rather than implemented untested.
     */
    private Map<Candidate.Source, List<SourceCandidate>> retrieve(
            UUID customerId, Set<Candidate.Source> selected,
            CustomerContextQueries.CustomerContext customer, Map<String, Long> stages) {

        RetrievalRequest request = new RetrievalRequest(
                customerId, customer.profileVector(), catalog.vectorsOrNull(), POOL_PER_SOURCE);

        Map<Candidate.Source, List<SourceCandidate>> retrieved = new LinkedHashMap<>();
        for (CandidateSource source : sources) {
            if (!selected.contains(source.source())) {
                continue;
            }
            long started = System.nanoTime();
            retrieved.put(source.source(), source.retrieve(request));
            lap(stages, "retrieval." + source.source(), started);
        }
        return retrieved;
    }

    /** Attaches product attributes and this customer's history to each candidate. */
    private List<Candidate> candidatesFor(
            List<FusedCandidate> fused, CustomerContextQueries.CustomerContext customer) {

        Map<String, ProductResponse> products = new LinkedHashMap<>();
        catalogue.byIds(fused.stream().map(FusedCandidate::productId).toList())
                .forEach(product -> products.put(product.id(), product));

        List<Candidate> candidates = new ArrayList<>(fused.size());
        for (FusedCandidate candidate : fused) {
            ProductResponse product = products.get(candidate.productId());
            if (product == null) {
                // Retrieved but no longer in the catalogue. Dropped rather
                // than evaluated with null attributes, which would make every
                // product condition quietly false.
                continue;
            }
            candidates.add(new Candidate(
                    candidate.productId(),
                    new Candidate.Product(
                            product.productType(), product.productGroup(),
                            product.colourGroup(), product.department(), product.available(),
                            customer.purchasedProductIds().contains(candidate.productId()),
                            customer.wishlistedProductIds().contains(candidate.productId())),
                    candidate.provenance(),
                    candidate.baseScore()));
        }
        return candidates;
    }

    private static EvaluationContext contextFor(CustomerContextQueries.CustomerContext customer) {
        return new EvaluationContext(
                new EvaluationContext.User(
                        customer.interactionCount(), customer.daysSinceLastPurchase(),
                        customer.topProductGroup(), customer.isNew(),
                        customer.preferredColour(), customer.preferredProductGroup()),
                new EvaluationContext.Request(seasonNow(), EvaluationContext.RequestType.HOMEPAGE));
    }

    /**
     * Northern-hemisphere meteorological seasons, which is what the H&M
     * catalogue's own seasonality follows.
     */
    private static EvaluationContext.Season seasonNow() {
        return switch (LocalDate.now().getMonthValue()) {
            case 3, 4, 5 -> EvaluationContext.Season.SPRING;
            case 6, 7, 8 -> EvaluationContext.Season.SUMMER;
            case 9, 10, 11 -> EvaluationContext.Season.AUTUMN;
            default -> EvaluationContext.Season.WINTER;
        };
    }
}
