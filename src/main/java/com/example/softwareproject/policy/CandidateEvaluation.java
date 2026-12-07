package com.example.softwareproject.policy;

import java.util.List;

/**
 * The outcome of the candidate phase: surviving candidates in final order,
 * plus every policy effect that produced it.
 */
public record CandidateEvaluation(
        List<ScoredCandidate> ranked,
        List<PolicyApplication> applications) {

    public record ScoredCandidate(
            String productId,
            double baseScore,
            double adjustment,
            double finalScore) {
    }

    /** Convenience for assertions and for the API layer. */
    public List<String> rankedProductIds() {
        return ranked.stream().map(ScoredCandidate::productId).toList();
    }
}
