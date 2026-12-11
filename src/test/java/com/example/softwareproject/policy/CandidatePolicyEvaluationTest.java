package com.example.softwareproject.policy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.example.softwareproject.policy.PolicyFixtures.SUMMER_HOMEPAGE;
import static com.example.softwareproject.policy.PolicyFixtures.boost;
import static com.example.softwareproject.policy.PolicyFixtures.candidate;
import static com.example.softwareproject.policy.PolicyFixtures.candidateWithNullColour;
import static com.example.softwareproject.policy.PolicyFixtures.colourIs;
import static com.example.softwareproject.policy.PolicyFixtures.disabled;
import static com.example.softwareproject.policy.PolicyFixtures.groupIs;
import static com.example.softwareproject.policy.PolicyFixtures.hard;
import static com.example.softwareproject.policy.PolicyFixtures.matchesAnything;
import static com.example.softwareproject.policy.PolicyFixtures.penalize;
import static com.example.softwareproject.policy.PolicyFixtures.purchasedCandidate;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Candidate-phase evaluation, from the test table in
 * docs/design/policy-engine.md section 9.
 *
 * Written before the implementation exists: every test here must fail against
 * the unimplemented evaluator before any logic is written. The cases come from
 * the specification, not from reading an implementation.
 *
 * Stories S-22 (hard-then-soft evaluation) and S-23 (determinism).
 */
class CandidatePolicyEvaluationTest {

    private static final double CAP = 0.5;

    private final CandidatePolicyEvaluator evaluator = new CandidatePolicyEvaluator(CAP);

    // ------------------------------------------------------------- precedence

    @Test
    @DisplayName("A hard exclusion beats a soft boost, however large")
    void hardExclusionBeatsSoftBoost() {
        List<Policy> policies = List.of(
                hard("exclude-purchased", 10,
                        ConditionGroup.all(new Condition(
                                ConditionField.PRODUCT_PURCHASED_BY_USER,
                                Condition.Operator.EQ, true))),
                boost("boost-everything", 20, 1.0, matchesAnything()));

        CandidateEvaluation result = evaluator.evaluate(
                List.of(purchasedCandidate("P1", 0.5)), policies, SUMMER_HOMEPAGE);

        assertTrue(result.ranked().isEmpty(), "a hard-excluded candidate must not survive");
        assertTrue(result.applications().stream()
                        .anyMatch(a -> a.effect() == PolicyApplication.Effect.EXCLUDED
                                && a.policyId().equals("exclude-purchased")),
                "the exclusion must be attributed");
    }

    @Test
    @DisplayName("Priority cannot let a soft policy outrank a hard one")
    void softPolicyAtLowerPriorityStillLosesToHard() {
        // The soft policy sorts first by priority, so if precedence depended on
        // evaluation order rather than on the two-pass structure, it would win.
        List<Policy> policies = List.of(
                boost("boost-first", 1, 1.0, matchesAnything()),
                hard("exclude-later", 99,
                        ConditionGroup.all(new Condition(
                                ConditionField.PRODUCT_PURCHASED_BY_USER,
                                Condition.Operator.EQ, true))));

        CandidateEvaluation result = evaluator.evaluate(
                List.of(purchasedCandidate("P1", 0.5)), policies, SUMMER_HOMEPAGE);

        assertTrue(result.ranked().isEmpty());
    }

    // ------------------------------------------------------------------ order

    @Test
    @DisplayName("Equal priorities break by policy id, ascending")
    void equalPriorityBreaksByIdAscending() {
        List<Policy> policies = List.of(
                boost("b-second", 10, 0.1, matchesAnything()),
                boost("a-first", 10, 0.2, matchesAnything()));

        CandidateEvaluation result = evaluator.evaluate(
                List.of(candidate("P1", 0.5)), policies, SUMMER_HOMEPAGE);

        List<String> attributedOrder = result.applications().stream()
                .filter(a -> a.productId().equals("P1"))
                .map(PolicyApplication::policyId)
                .toList();

        assertEquals(List.of("a-first", "b-second"), attributedOrder);
    }

    // -------------------------------------------------------------------- cap

    @Test
    @DisplayName("The cap applies to the summed adjustment, not to each policy")
    void sixBoostsClampToTheCap() {
        List<Policy> policies = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            policies.add(boost("boost-" + i, 10 + i, 0.2, matchesAnything()));
        }

        CandidateEvaluation result = evaluator.evaluate(
                List.of(candidate("P1", 0.5)), policies, SUMMER_HOMEPAGE);

        assertEquals(CAP, result.ranked().get(0).adjustment(),
                "six boosts of 0.2 must clamp to the cap, not sum to 1.2");
    }

    @Test
    @DisplayName("A net penalty clamps to the negative cap")
    void netPenaltyClampsToNegativeCap() {
        List<Policy> policies = List.of(
                boost("boost", 10, 0.4, matchesAnything()),
                penalize("penalty", 20, 0.9, matchesAnything()));

        CandidateEvaluation result = evaluator.evaluate(
                List.of(candidate("P1", 0.5)), policies, SUMMER_HOMEPAGE);

        assertEquals(-CAP, result.ranked().get(0).adjustment());
    }

    @Test
    @DisplayName("Opposing soft policies net to zero and both are attributed")
    void opposingSoftPoliciesNetToZero() {
        List<Policy> policies = List.of(
                boost("boost", 10, 0.2, matchesAnything()),
                penalize("penalty", 20, 0.2, matchesAnything()));

        CandidateEvaluation result = evaluator.evaluate(
                List.of(candidate("P1", 0.5)), policies, SUMMER_HOMEPAGE);

        assertEquals(0.0, result.ranked().get(0).adjustment());
        assertEquals(0.5, result.ranked().get(0).finalScore());
        assertEquals(2, result.applications().size(),
                "a policy that fired must be attributed even when it nets out");
    }

    // ---------------------------------------------------------------- enabled

    @Test
    @DisplayName("A disabled policy is never evaluated and never attributed")
    void disabledPolicyHasNoEffect() {
        Policy wouldExclude = disabled(hard("exclude-purchased", 10,
                ConditionGroup.all(new Condition(
                        ConditionField.PRODUCT_PURCHASED_BY_USER,
                        Condition.Operator.EQ, true))));

        CandidateEvaluation result = evaluator.evaluate(
                List.of(purchasedCandidate("P1", 0.5)),
                List.of(wouldExclude), SUMMER_HOMEPAGE);

        assertEquals(1, result.ranked().size());
        assertTrue(result.applications().isEmpty());
    }

    // ------------------------------------------------------------------ nulls

    @Test
    @DisplayName("A condition on a null attribute is false and does not throw")
    void conditionOnNullAttributeIsFalse() {
        CandidateEvaluation result = evaluator.evaluate(
                List.of(candidateWithNullColour("P1", 0.5)),
                List.of(hard("exclude-black", 10, colourIs("Black"))),
                SUMMER_HOMEPAGE);

        assertEquals(1, result.ranked().size(),
                "a null colour must not match EQ Black, and must not throw");
    }

    @Test
    @DisplayName("EXISTS on a null attribute is false")
    void existsOnNullAttributeIsFalse() {
        Policy policy = hard("exclude-with-colour", 10,
                ConditionGroup.all(new Condition(
                        ConditionField.PRODUCT_COLOUR_GROUP,
                        Condition.Operator.EXISTS, null)));

        CandidateEvaluation result = evaluator.evaluate(
                List.of(candidateWithNullColour("P1", 0.5)),
                List.of(policy), SUMMER_HOMEPAGE);

        assertEquals(1, result.ranked().size());
    }

    @Test
    @DisplayName("NOT_EXISTS on a null attribute is true: a missing value can be matched (defect 51)")
    void notExistsOnNullAttributeIsTrue() {
        Policy policy = hard("exclude-without-colour", 10,
                ConditionGroup.all(new Condition(
                        ConditionField.PRODUCT_COLOUR_GROUP,
                        Condition.Operator.NOT_EXISTS, null)));

        CandidateEvaluation result = evaluator.evaluate(
                List.of(candidateWithNullColour("P1", 0.5), candidate("P2", 0.4, "Dresses", "Black")),
                List.of(policy), SUMMER_HOMEPAGE);

        assertEquals(List.of("P2"), result.rankedProductIds());
    }

    // ----------------------------------------------------------- determinism

    @Test
    @DisplayName("The same inputs produce the same output, one hundred times")
    void repeatedEvaluationIsIdentical() {
        List<Candidate> candidates = List.of(
                candidate("P1", 0.50, "Dresses", "Black"),
                candidate("P2", 0.50, "Trousers", "Blue"),
                candidate("P3", 0.40, "Dresses", "Red"));
        List<Policy> policies = List.of(
                boost("boost-dresses", 10, 0.1, groupIs("Dresses")),
                penalize("penalize-blue", 20, 0.05, colourIs("Blue")));

        CandidateEvaluation first = evaluator.evaluate(candidates, policies, SUMMER_HOMEPAGE);

        for (int run = 0; run < 100; run++) {
            CandidateEvaluation again = evaluator.evaluate(candidates, policies, SUMMER_HOMEPAGE);
            assertEquals(first.rankedProductIds(), again.rankedProductIds());
            for (int i = 0; i < first.ranked().size(); i++) {
                assertEquals(first.ranked().get(i).finalScore(),
                        again.ranked().get(i).finalScore());
            }
        }
    }

    @Test
    @DisplayName("Shuffling the policy input order changes nothing, bit for bit")
    void shuffledPolicyOrderProducesIdenticalScores() {
        // Floating-point addition is not associative, so summing adjustments in
        // a different order can change the last bit of a score and therefore
        // the ordering of near-ties. The (priority, id) iteration order is part
        // of the specification for exactly this reason.
        List<Candidate> candidates = List.of(
                candidate("P1", 0.50, "Dresses", "Black"),
                candidate("P2", 0.50, "Dresses", "Blue"));
        List<Policy> canonical = List.of(
                boost("b1", 10, 0.1, groupIs("Dresses")),
                boost("b2", 20, 0.07, groupIs("Dresses")),
                boost("b3", 30, 0.013, groupIs("Dresses")),
                penalize("p1", 40, 0.021, colourIs("Blue")));

        CandidateEvaluation expected = evaluator.evaluate(candidates, canonical, SUMMER_HOMEPAGE);

        List<Policy> shuffled = new ArrayList<>(canonical);
        for (int run = 0; run < 100; run++) {
            Collections.shuffle(shuffled);
            CandidateEvaluation actual = evaluator.evaluate(candidates, shuffled, SUMMER_HOMEPAGE);

            assertEquals(expected.rankedProductIds(), actual.rankedProductIds());
            for (int i = 0; i < expected.ranked().size(); i++) {
                assertEquals(
                        Double.doubleToRawLongBits(expected.ranked().get(i).finalScore()),
                        Double.doubleToRawLongBits(actual.ranked().get(i).finalScore()),
                        "scores must be bit-identical regardless of input order");
            }
        }
    }

    @Test
    @DisplayName("Candidates with equal final scores order by product id, ascending")
    void equalScoresBreakByProductId() {
        List<Candidate> candidates = List.of(
                candidate("P9", 0.5),
                candidate("P1", 0.5),
                candidate("P5", 0.5));

        CandidateEvaluation result = evaluator.evaluate(candidates, List.of(), SUMMER_HOMEPAGE);

        assertEquals(List.of("P1", "P5", "P9"), result.rankedProductIds());
    }

    @Test
    @DisplayName("Higher final score ranks first")
    void higherScoreRanksFirst() {
        List<Candidate> candidates = List.of(
                candidate("P1", 0.20, "Trousers", "Black"),
                candidate("P2", 0.10, "Dresses", "Black"));

        CandidateEvaluation result = evaluator.evaluate(
                candidates,
                List.of(boost("boost-dresses", 10, 0.3, groupIs("Dresses"))),
                SUMMER_HOMEPAGE);

        assertEquals(List.of("P2", "P1"), result.rankedProductIds(),
                "P2 at 0.10 boosted by 0.3 must outrank P1 at 0.20");
    }

    // ------------------------------------------------------------- exhaustion

    @Test
    @DisplayName("Excluding every candidate yields an empty list, not an exception")
    void excludingEveryCandidateIsNotAnError() {
        CandidateEvaluation result = evaluator.evaluate(
                List.of(purchasedCandidate("P1", 0.5), purchasedCandidate("P2", 0.4)),
                List.of(hard("exclude-purchased", 10,
                        ConditionGroup.all(new Condition(
                                ConditionField.PRODUCT_PURCHASED_BY_USER,
                                Condition.Operator.EQ, true)))),
                SUMMER_HOMEPAGE);

        assertTrue(result.ranked().isEmpty());
        assertEquals(2, result.applications().size(),
                "both exclusions must still be attributed");
    }

    @Test
    @DisplayName("No policies at all leaves base scores untouched")
    void noPoliciesLeavesScoresUnchanged() {
        CandidateEvaluation result = evaluator.evaluate(
                List.of(candidate("P1", 0.42)), List.of(), SUMMER_HOMEPAGE);

        assertEquals(0.42, result.ranked().get(0).finalScore());
        assertEquals(0.0, result.ranked().get(0).adjustment());
        assertTrue(result.applications().isEmpty());
    }

    // ---------------------------------------------------------------- dry run

    @Test
    @DisplayName("A dry run reports every hard policy that would exclude, not just the first")
    void dryRunDoesNotShortCircuitTheHardPass() {
        ConditionGroup purchased = ConditionGroup.all(new Condition(
                ConditionField.PRODUCT_PURCHASED_BY_USER, Condition.Operator.EQ, true));
        List<Policy> policies = List.of(
                hard("exclude-a", 10, purchased),
                hard("exclude-b", 20, purchased));

        CandidateEvaluation normal = evaluator.evaluate(
                List.of(purchasedCandidate("P1", 0.5)), policies, SUMMER_HOMEPAGE, false);
        CandidateEvaluation preview = evaluator.evaluate(
                List.of(purchasedCandidate("P1", 0.5)), policies, SUMMER_HOMEPAGE, true);

        assertEquals(1, normal.applications().size(),
                "normal evaluation short-circuits after the first exclusion");
        assertEquals(2, preview.applications().size(),
                "a dry run reports both exclusions");
    }

    // --------------------------------------------------- scope and immutability

    @Test
    @DisplayName("Policies of another scope are ignored here")
    void otherScopesAreIgnored() {
        Policy preRetrieval = new Policy("disable-bpr", "disable-bpr",
                Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD, 10, true,
                matchesAnything(), PolicyAction.exclude());

        CandidateEvaluation result = evaluator.evaluate(
                List.of(candidate("P1", 0.5)), List.of(preRetrieval), SUMMER_HOMEPAGE);

        assertEquals(1, result.ranked().size());
        assertTrue(result.applications().isEmpty());
    }

    @Test
    @DisplayName("Evaluation does not mutate the inputs it is given")
    void evaluationDoesNotMutateItsInputs() {
        List<Candidate> candidates = List.of(candidate("P1", 0.5), candidate("P2", 0.4));
        List<Policy> policies = List.of(boost("b", 10, 0.1, matchesAnything()));

        evaluator.evaluate(candidates, policies, SUMMER_HOMEPAGE);

        assertEquals(2, candidates.size());
        assertEquals(0.5, candidates.get(0).baseScore());
        assertEquals("P1", candidates.get(0).productId());
        assertFalse(policies.isEmpty());
    }
}
