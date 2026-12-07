package com.example.softwareproject.policy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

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
        assertEquals(16, ConditionField.values().length,
                "policy-engine.md section 3.2 lists 16 fields");
        assertTrue(List.of(ConditionField.values()).contains(ConditionField.CONTEXT_SEASON));
        assertTrue(List.of(ConditionField.values()).contains(ConditionField.CONTEXT_REQUEST_TYPE));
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
}
