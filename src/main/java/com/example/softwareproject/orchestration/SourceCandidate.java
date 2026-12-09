package com.example.softwareproject.orchestration;

/**
 * One product a source put forward, with where it placed and what it scored.
 *
 * The rank is kept as well as the score because scores are not comparable
 * between sources — BPR returns unbounded values around 2.7, visual
 * similarity is a cosine in [-1, 1] — and the fusion uses rank rather than
 * score for exactly that reason. The score is carried so that
 * `candidate.source_score` is available to policies and so the provenance
 * recorded against a recommendation is complete.
 *
 * Rank starts at 1.
 */
public record SourceCandidate(String productId, int rank, double score) {
}
