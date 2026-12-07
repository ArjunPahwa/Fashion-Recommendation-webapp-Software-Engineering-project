package com.example.softwareproject.policy;

import java.util.List;

/**
 * Evaluates CANDIDATE-scope policies: a hard pass, then a soft pass, then
 * ranking.
 *
 * Specified in docs/design/policy-engine.md sections 4.1 to 4.4. Not yet
 * implemented: the tests in CandidatePolicyEvaluationTest are written first
 * and must fail before any logic is added here.
 */
public final class CandidatePolicyEvaluator {

    private final double adjustmentCap;

    public CandidatePolicyEvaluator(double adjustmentCap) {
        this.adjustmentCap = adjustmentCap;
    }

    /**
     * @param dryRun when true the hard pass does not short-circuit, so the
     *               preview can report every policy that would exclude a
     *               product rather than only the first
     */
    public CandidateEvaluation evaluate(
            List<Candidate> candidates,
            List<Policy> policies,
            EvaluationContext context,
            boolean dryRun) {

        throw new UnsupportedOperationException("not implemented yet");
    }

    public CandidateEvaluation evaluate(
            List<Candidate> candidates,
            List<Policy> policies,
            EvaluationContext context) {

        return evaluate(candidates, policies, context, false);
    }
}
