package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.Candidate;

import java.util.List;

/**
 * A product after merging and fusion, before the policy engine sees it.
 *
 * Carries both scores on purpose. The fused score is the raw reciprocal rank
 * sum, which is tiny — a rank-1 hit is about 0.0164 — and the base score is
 * that rescaled to [0, 1] so it is on the same scale as a policy adjustment.
 * Keeping both means the workflow record can show what fusion actually
 * produced, rather than only what survived rescaling.
 */
public record FusedCandidate(
        String productId,
        List<Candidate.SourceHit> provenance,
        double fusedScore,
        double baseScore) {
}
