package com.example.softwareproject.policy;

import java.util.List;

/**
 * The post-ranking phase: policy-engine.md section 4.5.
 *
 * Not implemented yet: the tests in PostRankingEvaluatorTest come first.
 */
public final class PostRankingEvaluator {

    public PostRankingEvaluation select(
            List<Candidate> ranked, List<Policy> policies,
            EvaluationContext context, int limit) {

        throw new UnsupportedOperationException("post-ranking not implemented");
    }
}
