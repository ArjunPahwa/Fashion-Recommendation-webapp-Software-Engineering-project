package com.example.softwareproject.policy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression tests for defect 8: context.season and context.request_type were
 * specified in docs/design/policy-engine.md section 3.2 but absent from
 * ConditionField, so the specification's own worked example — boost dresses in
 * summer — could not be expressed.
 *
 * These could not be written test-first: a test naming ConditionField.
 * CONTEXT_SEASON does not compile until the constant exists, so the production
 * change had to come first. Recorded in the defect log rather than glossed
 * over, because it is a genuine limit of test-first on type-level changes.
 */
class ContextFieldTest {

    private static final double CAP = 0.5;

    private final CandidatePolicyEvaluator evaluator = new CandidatePolicyEvaluator(CAP);

    private static EvaluationContext inSeason(EvaluationContext.Season season) {
        return new EvaluationContext(
                new EvaluationContext.User(25, 10, "Jersey Basic", false),
                new EvaluationContext.Request(
                        season, EvaluationContext.RequestType.HOMEPAGE));
    }

    private static Candidate dress() {
        return new Candidate("P1",
                new Candidate.Product("Dress", "Dresses", "Black",
                        "Womenswear", true, false, false),
                List.of(new Candidate.SourceHit(Candidate.Source.VISUAL, 1, 0.9)),
                0.5);
    }

    private static Policy summerDresses() {
        return new Policy("summer-dresses", "Boost dresses in summer",
                Policy.Scope.CANDIDATE, Policy.Type.SOFT, 100, true,
                ConditionGroup.all(
                        new Condition(ConditionField.PRODUCT_GROUP,
                                Condition.Operator.EQ, "Dresses"),
                        new Condition(ConditionField.CONTEXT_SEASON,
                                Condition.Operator.EQ, "SUMMER")),
                PolicyAction.boost(0.2));
    }

    @Test
    @DisplayName("The registry carries every field the specification lists")
    void registryMatchesTheSpecification() {
        assertEquals(21, ConditionField.values().length,
                "policy-engine.md section 3.2 lists 18 fields, and increment 9 adds three");
        assertTrue(List.of(ConditionField.values()).contains(ConditionField.USER_SHOPPING_FOR));
        assertTrue(List.of(ConditionField.values()).contains(ConditionField.USER_AGE));
        assertTrue(List.of(ConditionField.values()).contains(ConditionField.PRODUCT_INDEX_GROUP));
        assertTrue(List.of(ConditionField.values()).contains(ConditionField.CONTEXT_SEASON));
        assertTrue(List.of(ConditionField.values()).contains(ConditionField.CONTEXT_REQUEST_TYPE));
        assertTrue(List.of(ConditionField.values()).contains(ConditionField.USER_PREFERRED_COLOUR));
        assertTrue(List.of(ConditionField.values())
                .contains(ConditionField.USER_PREFERRED_PRODUCT_GROUP));
    }

    // ------------------------------------------------------ stated preferences

    @Test
    @DisplayName("A policy can boost the colour a customer said they prefer")
    void statedColourPreferenceBoosts() {
        // Why this is a policy field and not ranking code: how much a stated
        // preference is worth becomes an administrator's choice, changed
        // without a deployment.
        CandidateEvaluation evaluation = evaluator.evaluate(
                List.of(dress()), List.of(preferredColourBoost()), preferring("Black", null));

        assertEquals(0.5 + 0.15, evaluation.ranked().get(0).finalScore(), 1e-9);
    }

    @Test
    @DisplayName("The boost does not apply when the customer prefers another colour")
    void statedColourPreferenceDoesNotApplyToOthers() {
        CandidateEvaluation evaluation = evaluator.evaluate(
                List.of(dress()), List.of(preferredColourBoost()), preferring("Blue", null));

        assertEquals(0.5, evaluation.ranked().get(0).finalScore(), 1e-9);
    }

    @Test
    @DisplayName("A customer who stated no preference is unaffected, not matched")
    void absentPreferenceMatchesNothing() {
        // Someone who skipped onboarding. A null preference makes the
        // condition false, so the policy has no effect on them rather than
        // applying to every candidate.
        CandidateEvaluation evaluation = evaluator.evaluate(
                List.of(dress()), List.of(preferredColourBoost()), preferring(null, null));

        assertEquals(0.5, evaluation.ranked().get(0).finalScore(), 1e-9);
    }

    @Test
    @DisplayName("A stated product group preference is readable too")
    void statedProductGroupPreferenceIsReadable() {
        Policy policy = new Policy("prefers-group", "Boost the stated product group",
                Policy.Scope.CANDIDATE, Policy.Type.SOFT, 10, true,
                ConditionGroup.all(new Condition(
                        ConditionField.USER_PREFERRED_PRODUCT_GROUP,
                        Condition.Operator.EQ, "Dresses")),
                PolicyAction.boost(0.1));

        CandidateEvaluation evaluation = evaluator.evaluate(
                List.of(dress()), List.of(policy), preferring(null, "Dresses"));

        assertEquals(0.5 + 0.1, evaluation.ranked().get(0).finalScore(), 1e-9);
    }

    private static Policy preferredColourBoost() {
        return new Policy("prefers-colour", "Boost the stated colour",
                Policy.Scope.CANDIDATE, Policy.Type.SOFT, 10, true,
                ConditionGroup.all(
                        new Condition(ConditionField.PRODUCT_COLOUR_GROUP,
                                Condition.Operator.EQ, "Black"),
                        new Condition(ConditionField.USER_PREFERRED_COLOUR,
                                Condition.Operator.EQ, "Black")),
                PolicyAction.boost(0.15));
    }

    private static EvaluationContext preferring(String colour, String productGroup) {
        return new EvaluationContext(
                new EvaluationContext.User(25, 10, "Jersey Basic", false,
                        colour, productGroup),
                new EvaluationContext.Request(
                        EvaluationContext.Season.SUMMER,
                        EvaluationContext.RequestType.HOMEPAGE));
    }

    @Test
    @DisplayName("The specification's worked example applies in summer")
    void seasonalBoostAppliesInSeason() {
        CandidateEvaluation result = evaluator.evaluate(
                List.of(dress()), List.of(summerDresses()),
                inSeason(EvaluationContext.Season.SUMMER));

        assertEquals(0.2, result.ranked().get(0).adjustment());
    }

    @Test
    @DisplayName("The same policy does nothing out of season")
    void seasonalBoostDoesNothingOutOfSeason() {
        CandidateEvaluation result = evaluator.evaluate(
                List.of(dress()), List.of(summerDresses()),
                inSeason(EvaluationContext.Season.WINTER));

        assertEquals(0.0, result.ranked().get(0).adjustment());
        assertTrue(result.applications().isEmpty());
    }

    @Test
    @DisplayName("Request type is readable by a policy")
    void requestTypeIsReadable() {
        Policy homepageOnly = new Policy("homepage-boost", "Boost on the homepage",
                Policy.Scope.CANDIDATE, Policy.Type.SOFT, 10, true,
                ConditionGroup.all(new Condition(ConditionField.CONTEXT_REQUEST_TYPE,
                        Condition.Operator.EQ, "HOMEPAGE")),
                PolicyAction.boost(0.1));

        CandidateEvaluation result = evaluator.evaluate(
                List.of(dress()), List.of(homepageOnly),
                inSeason(EvaluationContext.Season.SUMMER));

        assertEquals(0.1, result.ranked().get(0).adjustment());
    }

    @Test
    @DisplayName("A null request resolves context fields to null rather than throwing")
    void nullRequestDoesNotThrow() {
        EvaluationContext noRequest = new EvaluationContext(
                new EvaluationContext.User(0, null, null, true), null);

        CandidateEvaluation result = evaluator.evaluate(
                List.of(dress()), List.of(summerDresses()), noRequest);

        assertEquals(1, result.ranked().size());
        assertEquals(0.0, result.ranked().get(0).adjustment());
    }

    // ----------------------------------------- shopping-for and age (increment 9)

    private static EvaluationContext shopper(String shoppingFor, Integer age) {
        return new EvaluationContext(
                new EvaluationContext.User(3, null, null, false, null, null, shoppingFor, age),
                new EvaluationContext.Request(
                        EvaluationContext.Season.WINTER, EvaluationContext.RequestType.HOMEPAGE));
    }

    private static Candidate product(String id, String indexGroup) {
        return new Candidate(id,
                new Candidate.Product("Trousers", "Garment Lower body", "Black",
                        "Trouser", indexGroup, true, false, false),
                List.of(new Candidate.SourceHit(Candidate.Source.POPULARITY, 1, 0.9)),
                0.5);
    }

    /** The rule increment 9 seeds: a Menswear shopper sees only Menswear. */
    private static Policy menswearOnly() {
        return new Policy("menswear-only", "Menswear shoppers see Menswear",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, true,
                ConditionGroup.all(
                        new Condition(ConditionField.USER_SHOPPING_FOR,
                                Condition.Operator.EQ, "Menswear"),
                        new Condition(ConditionField.PRODUCT_INDEX_GROUP,
                                Condition.Operator.NEQ, "Menswear")),
                PolicyAction.exclude());
    }

    private Set<String> kept(EvaluationContext context, Candidate... candidates) {
        return Set.copyOf(evaluator.evaluate(List.of(candidates), List.of(menswearOnly()), context)
                .rankedProductIds());
    }

    @Test
    @DisplayName("A Menswear shopper's Ladieswear candidate is excluded, and Menswear is kept")
    void menswearShopperSeesMenswear() {
        assertEquals(Set.of("men"), kept(shopper("Menswear", null),
                product("men", "Menswear"), product("ladies", "Ladieswear")));
    }

    @Test
    @DisplayName("The same rule leaves a Ladieswear shopper's candidates alone")
    void otherShoppersAreUnaffected() {
        assertEquals(Set.of("men", "ladies"), kept(shopper("Ladieswear", null),
                product("men", "Menswear"), product("ladies", "Ladieswear")));
    }

    @Test
    @DisplayName("A customer who has not said what they shop for is unaffected")
    void silentCustomerIsUnaffected() {
        assertEquals(Set.of("men", "ladies"), kept(shopper(null, null),
                product("men", "Menswear"), product("ladies", "Ladieswear")));
    }

    @Test
    @DisplayName("A product whose index group is unknown is not excluded: unknown is not a mismatch")
    void unknownIndexGroupIsKept() {
        // The engine evaluates a condition on null as false (V3), so NEQ on an
        // absent index group does not fire. Every imported product has one.
        assertEquals(Set.of("unknown"), kept(shopper("Menswear", null), product("unknown", null)));
    }

    @Test
    @DisplayName("Age is readable by a policy, and an unstated age matches nothing")
    void ageIsReadable() {
        Policy youngerBoost = new Policy("under-25", "Boost for under 25",
                Policy.Scope.CANDIDATE, Policy.Type.SOFT, 100, true,
                ConditionGroup.all(new Condition(ConditionField.USER_AGE,
                        Condition.Operator.LT, 25)),
                PolicyAction.boost(0.2));

        assertEquals(1, evaluator.evaluate(List.of(product("p", "Sport")), List.of(youngerBoost),
                shopper(null, 22)).applications().size());
        assertTrue(evaluator.evaluate(List.of(product("p", "Sport")), List.of(youngerBoost),
                shopper(null, 40)).applications().isEmpty());
        assertTrue(evaluator.evaluate(List.of(product("p", "Sport")), List.of(youngerBoost),
                shopper(null, null)).applications().isEmpty());
    }
}
