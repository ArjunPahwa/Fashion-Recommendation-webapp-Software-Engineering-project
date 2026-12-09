package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.Candidate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Merges per-source candidate lists into one comparable set.
 *
 * Fusion works on rank rather than score because the sources' scores are not
 * comparable: the research pipeline's own output has a BPR score of 2.77
 * beside a visual score of 0.71 for the same rank-1 position. Rank is the one
 * thing every source produces on the same scale.
 *
 * orchestrator.md section 3. Story S-18.
 */
public class RankFusion {

    private final FusionWeights weights;

    public RankFusion(FusionWeights weights) {
        this.weights = weights;
    }

    /**
     * Candidates ordered by fused score, best first, each carrying every
     * source that produced it and a base score rescaled to [0, 1].
     */
    public List<FusedCandidate> fuse(
            Map<Candidate.Source, List<SourceCandidate>> bySource) {

        Map<String, List<Candidate.SourceHit>> hits = collectHits(bySource);
        if (hits.isEmpty()) {
            return List.of();
        }

        Map<String, Double> fused = new LinkedHashMap<>();
        double lowest = Double.POSITIVE_INFINITY;
        double highest = Double.NEGATIVE_INFINITY;

        for (Map.Entry<String, List<Candidate.SourceHit>> entry : hits.entrySet()) {
            double score = 0.0;
            for (Candidate.SourceHit hit : entry.getValue()) {
                score += weights.weightFor(hit.source()) / (weights.k() + hit.rank());
            }
            fused.put(entry.getKey(), score);
            lowest = Math.min(lowest, score);
            highest = Math.max(highest, score);
        }

        // Rescaled to [0, 1] before the policy engine sees any of it. A
        // rank-1 fused score is about 0.0164, so a BOOST of 0.20 would be
        // more than ten times the entire base score and every soft policy
        // would swamp retrieval. After rescaling, base scores and policy
        // adjustments are on one scale and ADJUSTMENT_CAP means something.
        double range = highest - lowest;
        boolean degenerate = range == 0.0;

        List<FusedCandidate> candidates = new ArrayList<>(fused.size());
        for (Map.Entry<String, Double> entry : fused.entrySet()) {
            // Every candidate scoring the same is not hypothetical: it
            // happens with one candidate, and whenever two sources each
            // return a different product at the same rank. Dividing by the
            // range would be a division by zero.
            double base = degenerate ? 0.5 : (entry.getValue() - lowest) / range;
            candidates.add(new FusedCandidate(
                    entry.getKey(), hits.get(entry.getKey()), entry.getValue(), base));
        }

        candidates.sort(Comparator.comparingDouble(FusedCandidate::fusedScore).reversed()
                .thenComparing(FusedCandidate::productId));
        return List.copyOf(candidates);
    }

    /**
     * Every source hit per product, with both the products and each product's
     * hits in a fixed order.
     *
     * A TreeMap keyed by product id, walked in enum order over the sources.
     * Two reasons, and neither is tidiness. Summing in a varying order would
     * give different results for the same input, because floating-point
     * addition is not associative. And orchestrator.md section 4 requires
     * provenance sorted by source enum order, which the outer loop gives for
     * free.
     */
    private static Map<String, List<Candidate.SourceHit>> collectHits(
            Map<Candidate.Source, List<SourceCandidate>> bySource) {

        Map<String, List<Candidate.SourceHit>> hits = new TreeMap<>();
        for (Candidate.Source source : Candidate.Source.values()) {
            List<SourceCandidate> candidates = bySource.get(source);
            if (candidates == null) {
                continue;
            }
            for (SourceCandidate candidate : candidates) {
                hits.computeIfAbsent(candidate.productId(), key -> new ArrayList<>())
                        .add(new Candidate.SourceHit(
                                source, candidate.rank(), candidate.score()));
            }
        }
        return hits;
    }
}
