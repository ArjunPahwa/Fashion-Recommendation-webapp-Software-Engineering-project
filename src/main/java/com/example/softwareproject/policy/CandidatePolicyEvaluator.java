package com.example.softwareproject.policy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Evaluates CANDIDATE-scope policies: a hard pass, then a soft pass, then
 * ranking.
 *
 * Specified in docs/design/policy-engine.md sections 4.1 to 4.4.
 *
 * Plain Java with no Spring annotations, so it is unit-testable without an
 * application context (CLAUDE.md section 2).
 */
public final class CandidatePolicyEvaluator {

    /**
     * Policies are evaluated in this order, and the order is part of the
     * specification rather than an implementation detail.
     *
     * Two reasons. Attribution records effects in evaluation order, so the
     * order is observable. And floating-point addition is not associative:
     * summing the same adjustments in a different sequence can change the last
     * bit of a score, which changes the ranking of near-ties. A fixed total
     * order on policies is what makes the output reproducible.
     */
    private static final Comparator<Policy> EVALUATION_ORDER =
            Comparator.comparingInt(Policy::priority).thenComparing(Policy::id);

    /**
     * Equal final scores are broken by product id. Without this the ordering
     * of tied candidates depends on retrieval order, and ties are common once
     * adjustments clamp to the cap.
     */
    private static final Comparator<CandidateEvaluation.ScoredCandidate> RANKING_ORDER =
            Comparator.comparingDouble(CandidateEvaluation.ScoredCandidate::finalScore)
                    .reversed()
                    .thenComparing(CandidateEvaluation.ScoredCandidate::productId);

    private final double adjustmentCap;

    public CandidatePolicyEvaluator(double adjustmentCap) {
        if (adjustmentCap < 0) {
            throw new IllegalArgumentException("adjustmentCap must not be negative");
        }
        this.adjustmentCap = adjustmentCap;
    }

    /**
     * @param dryRun when true the hard pass does not short-circuit, so a
     *               preview can report every policy that would exclude a
     *               product rather than only the first
     */
    public CandidateEvaluation evaluate(
            List<Candidate> candidates,
            List<Policy> policies,
            EvaluationContext context,
            boolean dryRun) {

        List<Policy> hardPolicies = applicable(policies, Policy.Type.HARD);
        List<Policy> softPolicies = applicable(policies, Policy.Type.SOFT);

        List<PolicyApplication> applications = new ArrayList<>();

        // Hard pass. Candidates excluded here are absent from the soft pass,
        // which is what makes hard precedence structural: there is no code
        // path on which an adjustment competes with an exclusion, so no
        // adjustment can resurrect an excluded candidate however large it is.
        List<Candidate> survivors = new ArrayList<>();
        for (Candidate candidate : candidates) {
            boolean excluded = false;
            for (Policy policy : hardPolicies) {
                if (ConditionEvaluator.matches(policy.when(), candidate, context)) {
                    applications.add(
                            PolicyApplication.excluded(candidate.productId(), policy.id()));
                    excluded = true;
                    if (!dryRun) {
                        break;
                    }
                }
            }
            if (!excluded) {
                survivors.add(candidate);
            }
        }

        // Soft pass.
        List<CandidateEvaluation.ScoredCandidate> scored = new ArrayList<>();
        for (Candidate candidate : survivors) {
            double adjustment = 0.0;
            for (Policy policy : softPolicies) {
                if (ConditionEvaluator.matches(policy.when(), candidate, context)) {
                    double signedValue = policy.then().signedValue();
                    adjustment += signedValue;
                    applications.add(PolicyApplication.adjusted(
                            candidate.productId(), policy.id(), signedValue));
                }
            }
            // The cap applies to the total, not to each policy: ten boosts of
            // 0.2 clamp to the cap rather than summing to 2.0.
            double capped = Math.max(-adjustmentCap, Math.min(adjustmentCap, adjustment));
            scored.add(new CandidateEvaluation.ScoredCandidate(
                    candidate.productId(),
                    candidate.baseScore(),
                    capped,
                    candidate.baseScore() + capped));
        }

        scored.sort(RANKING_ORDER);

        return new CandidateEvaluation(List.copyOf(scored), List.copyOf(applications));
    }

    public CandidateEvaluation evaluate(
            List<Candidate> candidates,
            List<Policy> policies,
            EvaluationContext context) {

        return evaluate(candidates, policies, context, false);
    }

    /**
     * Selects the enabled CANDIDATE-scope policies of one type and sorts them
     * into evaluation order.
     *
     * A new list is built rather than sorting the caller's: the caller's list
     * must not be mutated, and the result must never be an unordered
     * collection, because iteration order decides the output.
     */
    private List<Policy> applicable(List<Policy> policies, Policy.Type type) {
        if (policies == null) {
            return List.of();
        }
        return policies.stream()
                .filter(policy -> policy != null)
                .filter(Policy::enabled)
                .filter(policy -> policy.scope() == Policy.Scope.CANDIDATE)
                .filter(policy -> policy.type() == type)
                .sorted(EVALUATION_ORDER)
                .toList();
    }
}
