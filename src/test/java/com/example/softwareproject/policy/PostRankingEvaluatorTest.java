package com.example.softwareproject.policy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The post-ranking phase: policy-engine.md section 4.5.
 *
 * The third declared scope, and until now the unimplemented one. An
 * administrator could create a CAP_PER_CATEGORY policy, watch it validate,
 * watch it save, see it in the list and toggle it on, and it would do
 * nothing — which is the precise fault this engine exists to make impossible.
 *
 * Plain unit tests: no Spring, no database. The deciding class has to be
 * testable without a context, per CLAUDE.md section 2.
 */
class PostRankingEvaluatorTest {

    private static final EvaluationContext CONTEXT = new EvaluationContext(
            new EvaluationContext.User(5, 10, "Garment Lower body", false),
            new EvaluationContext.Request(
                    EvaluationContext.Season.WINTER,
                    EvaluationContext.RequestType.HOMEPAGE));

    private final PostRankingEvaluator evaluator = new PostRankingEvaluator();

    @Test
    @DisplayName("With no cap policy the ranked order is returned untouched")
    void noCapLeavesTheOrderAlone() {
        List<Candidate> ranked = List.of(
                candidate("a1", "A"), candidate("a2", "A"), candidate("b1", "B"));

        PostRankingEvaluation result = evaluator.select(ranked, List.of(), CONTEXT, 3);

        assertEquals(List.of("a1", "a2", "b1"), result.productIds());
        assertEquals(List.of(), result.applications(), "nothing happened, so nothing is attributed");
        assertEquals(List.of(), result.overrides());
    }

    @Test
    @DisplayName("A cap admits at most N from each group, in ranked order")
    void capAdmitsAtMostNPerGroup() {
        List<Candidate> ranked = List.of(
                candidate("a1", "A"), candidate("a2", "A"), candidate("a3", "A"),
                candidate("b1", "B"), candidate("a4", "A"), candidate("b2", "B"));

        PostRankingEvaluation result =
                evaluator.select(ranked, List.of(cap("two", 10, 2)), CONTEXT, 4);

        // a3 and a4 are passed over because group A is full; b1 and b2 take
        // their places, which is the whole point of a diversity cap.
        assertEquals(List.of("a1", "a2", "b1", "b2"), result.productIds());
    }

    @Test
    @DisplayName("A strict cap still returns as many as were asked for")
    void strictCapStillFillsTheList() {
        // Section 4.5: skipped candidates are appended rather than dropped, so
        // a cap cannot return fewer recommendations than exist. A cap of one
        // over a single-group catalogue would otherwise return one product.
        List<Candidate> ranked = List.of(
                candidate("a1", "A"), candidate("a2", "A"), candidate("a3", "A"),
                candidate("a4", "A"), candidate("a5", "A"));

        PostRankingEvaluation result =
                evaluator.select(ranked, List.of(cap("one", 10, 1)), CONTEXT, 3);

        assertEquals(List.of("a1", "a2", "a3"), result.productIds(),
                "the filled places keep ranked order");
    }

    @Test
    @DisplayName("Every candidate the cap passed over is attributed")
    void everyCappedCandidateIsAttributed() {
        // No policy may change the output without saying so. A candidate the
        // cap moved down the list has been affected by a policy even if it
        // still appears in the result.
        List<Candidate> ranked = List.of(
                candidate("a1", "A"), candidate("a2", "A"), candidate("a3", "A"));

        PostRankingEvaluation result =
                evaluator.select(ranked, List.of(cap("one", 10, 1)), CONTEXT, 3);

        assertEquals(
                List.of(new PolicyApplication("a2", "one", PolicyApplication.Effect.CAPPED, null),
                        new PolicyApplication("a3", "one", PolicyApplication.Effect.CAPPED, null)),
                result.applications());
    }

    @Test
    @DisplayName("The first cap in evaluation order wins; the others are recorded as overridden")
    void firstCapWinsAndTheRestAreRecorded() {
        // Two caps are a configuration mistake, not a crash. The engine picks
        // deterministically and says which one it ignored, so an administrator
        // can see why their rule did nothing.
        List<Candidate> ranked = List.of(
                candidate("a1", "A"), candidate("a2", "A"), candidate("b1", "B"));

        PostRankingEvaluation result = evaluator.select(
                ranked, List.of(cap("strict", 20, 1), cap("loose", 10, 2)), CONTEXT, 3);

        assertEquals(List.of("a1", "a2", "b1"), result.productIds(),
                "the cap of 2 applied, so nothing moved");
        assertEquals(List.of(new PostRankingEvaluation.CapOverride("strict", 1)),
                result.overrides());
        assertTrue(result.applications().isEmpty());
    }

    @Test
    @DisplayName("A cap whose conditions do not match the customer does nothing")
    void unmatchedCapIsIgnored() {
        Policy elsewhere = new Policy("accessories-only", "cap accessory shoppers",
                Policy.Scope.POST_RANKING, Policy.Type.HARD, 10, true,
                ConditionGroup.all(new Condition(ConditionField.USER_TOP_PRODUCT_GROUP,
                        Condition.Operator.EQ, "Accessories")),
                new PolicyAction.CapPerCategory(1));

        List<Candidate> ranked = List.of(
                candidate("a1", "A"), candidate("a2", "A"), candidate("a3", "A"));

        PostRankingEvaluation result =
                evaluator.select(ranked, List.of(elsewhere), CONTEXT, 3);

        assertEquals(List.of("a1", "a2", "a3"), result.productIds());
        assertEquals(List.of(), result.overrides(),
                "a policy that did not match was not overridden, it simply did not apply");
    }

    @Test
    @DisplayName("A cap action in another scope is not a post-ranking cap")
    void capInAnotherScopeIsIgnored() {
        // The scope decides when a policy runs. Reading the action alone would
        // make a misfiled policy fire in a phase it was never validated for.
        Policy misfiled = new Policy("wrong-scope", "cap",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, true,
                matchesThisCustomer(), new PolicyAction.CapPerCategory(1));

        List<Candidate> ranked = List.of(
                candidate("a1", "A"), candidate("a2", "A"), candidate("a3", "A"));

        PostRankingEvaluation result =
                evaluator.select(ranked, List.of(misfiled), CONTEXT, 3);

        assertEquals(List.of("a1", "a2", "a3"), result.productIds());
        assertEquals(List.of(), result.applications());
    }

    // ---------------------------------------------------------------- fixture

    private static Policy cap(String id, int priority, int limit) {
        return new Policy(id, "cap " + limit, Policy.Scope.POST_RANKING, Policy.Type.HARD,
                priority, true, matchesThisCustomer(), new PolicyAction.CapPerCategory(limit));
    }

    private static ConditionGroup matchesThisCustomer() {
        return ConditionGroup.all(new Condition(ConditionField.USER_TOP_PRODUCT_GROUP,
                Condition.Operator.EQ, "Garment Lower body"));
    }

    private static Candidate candidate(String productId, String group) {
        return new Candidate(productId,
                new Candidate.Product("Type", group, "Black", "Dept", true, false, false),
                List.of(new Candidate.SourceHit(Candidate.Source.POPULARITY, 1, 1.0)),
                0.5);
    }
}
