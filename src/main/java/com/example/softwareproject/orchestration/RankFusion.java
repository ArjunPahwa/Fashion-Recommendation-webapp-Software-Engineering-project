package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.Candidate;

import java.util.List;
import java.util.Map;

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
        throw new UnsupportedOperationException("not implemented yet");
    }
}
