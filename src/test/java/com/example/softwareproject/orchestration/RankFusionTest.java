package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.Candidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Weighted reciprocal rank fusion, and the rescaling that follows it.
 *
 * orchestrator.md section 3. Plain unit tests: this is arithmetic over lists,
 * and it is the arithmetic the whole recommendation rests on.
 *
 * Story S-18.
 */
class RankFusionTest {

    private static final double K = 60.0;

    private final RankFusion fusion = new RankFusion(FusionWeights.defaults());

    // ----------------------------------------------------------- the formula

    @Test
    @DisplayName("A single source at rank one scores w over k plus one")
    void singleSourceRankOne() {
        List<FusedCandidate> fused = fusion.fuse(sources(
                Candidate.Source.POPULARITY, List.of(candidate("a", 1, 500.0))));

        assertEquals(1.0 / (K + 1), fused.get(0).fusedScore(), 1e-12);
    }

    @Test
    @DisplayName("A product found by two sources outscores one found by a single source")
    void severalSourcesOutweighOne() {
        // The property that justifies the whole approach: agreement between
        // independent sources is itself evidence.
        List<FusedCandidate> fused = fusion.fuse(sources(
                Candidate.Source.POPULARITY, List.of(candidate("both", 1, 500.0),
                        candidate("only-popular", 2, 400.0)),
                Candidate.Source.VISUAL, List.of(candidate("both", 1, 0.91))));

        assertEquals("both", fused.get(0).productId());
        assertEquals(2.0 / (K + 1), fused.get(0).fusedScore(), 1e-12);
        assertEquals(1.0 / (K + 2), fused.get(1).fusedScore(), 1e-12);
    }

    @Test
    @DisplayName("Incomparable raw scores do not affect the fused order")
    void rawScoreMagnitudeIsIgnored() {
        // A BPR score of 2.77 and a cosine of 0.71 describe the same rank-1
        // position. Fusion must see them as equal, which is the point.
        List<FusedCandidate> fused = fusion.fuse(sources(
                Candidate.Source.BPR, List.of(candidate("bpr-first", 1, 2.77)),
                Candidate.Source.VISUAL, List.of(candidate("visual-first", 1, 0.71))));

        assertEquals(fused.get(0).fusedScore(), fused.get(1).fusedScore(), 1e-12);
    }

    @Test
    @DisplayName("Source weights change the contribution")
    void weightsApply() {
        RankFusion weighted = new RankFusion(new FusionWeights(Map.of(
                Candidate.Source.BPR, 2.0,
                Candidate.Source.VISUAL, 1.0,
                Candidate.Source.POPULARITY, 1.0,
                Candidate.Source.CATEGORY, 1.0), K));

        List<FusedCandidate> fused = weighted.fuse(sources(
                Candidate.Source.BPR, List.of(candidate("from-bpr", 1, 2.77)),
                Candidate.Source.VISUAL, List.of(candidate("from-visual", 1, 0.91))));

        assertEquals("from-bpr", fused.get(0).productId());
        assertEquals(2.0 / (K + 1), fused.get(0).fusedScore(), 1e-12);
    }

    // --------------------------------------------------------- the rescaling

    @Test
    @DisplayName("Base scores are rescaled to span zero and one")
    void rescaledToUnitRange() {
        // Without this, a rank-1 fused score is about 0.0164 and a policy
        // BOOST of 0.20 would be more than ten times the entire base score,
        // so every soft policy would swamp retrieval completely.
        List<FusedCandidate> fused = fusion.fuse(sources(
                Candidate.Source.POPULARITY, List.of(
                        candidate("a", 1, 9.0), candidate("b", 2, 8.0), candidate("c", 3, 7.0))));

        assertEquals(1.0, fused.get(0).baseScore(), 1e-12);
        assertEquals(0.0, fused.get(2).baseScore(), 1e-12);
        assertTrue(fused.get(1).baseScore() > 0.0 && fused.get(1).baseScore() < 1.0,
                String.valueOf(fused.get(1).baseScore()));
    }

    @Test
    @DisplayName("A single candidate gets the midpoint, not a division by zero")
    void singleCandidateIsDegenerate() {
        List<FusedCandidate> fused = fusion.fuse(sources(
                Candidate.Source.POPULARITY, List.of(candidate("only", 1, 9.0))));

        assertEquals(0.5, fused.get(0).baseScore(), 1e-12);
    }

    @Test
    @DisplayName("Candidates that all fuse to the same score all get the midpoint")
    void allEqualIsDegenerate() {
        // Two sources, each returning a different product at rank 1. Every
        // fused score is identical, so max equals min and the rescaling would
        // divide by zero.
        List<FusedCandidate> fused = fusion.fuse(sources(
                Candidate.Source.BPR, List.of(candidate("x", 1, 2.0)),
                Candidate.Source.VISUAL, List.of(candidate("y", 1, 0.9))));

        assertEquals(0.5, fused.get(0).baseScore(), 1e-12);
        assertEquals(0.5, fused.get(1).baseScore(), 1e-12);
    }

    @Test
    @DisplayName("Nothing in gives nothing out")
    void noCandidates() {
        assertTrue(fusion.fuse(Map.of()).isEmpty());
        assertTrue(fusion.fuse(sources(Candidate.Source.VISUAL, List.of())).isEmpty());
    }

    // --------------------------------------------------------- the provenance

    @Test
    @DisplayName("A candidate keeps every source that produced it, in source order")
    void provenanceIsComplete() {
        List<FusedCandidate> fused = fusion.fuse(sources(
                Candidate.Source.VISUAL, List.of(candidate("both", 3, 0.80)),
                Candidate.Source.BPR, List.of(candidate("both", 1, 2.77))));

        List<Candidate.SourceHit> provenance = fused.get(0).provenance();
        assertEquals(2, provenance.size());
        assertEquals(Candidate.Source.VISUAL, provenance.get(0).source());
        assertEquals(Candidate.Source.BPR, provenance.get(1).source());
        assertEquals(3, provenance.get(0).rank());
        assertEquals(2.77, provenance.get(1).rawScore(), 1e-12);
    }

    @Test
    @DisplayName("Ties are broken by product id so the order never depends on map iteration")
    void tiesAreBrokenByProductId() {
        List<FusedCandidate> fused = fusion.fuse(sources(
                Candidate.Source.POPULARITY, List.of(candidate("zebra", 1, 5.0)),
                Candidate.Source.VISUAL, List.of(candidate("apple", 1, 0.5))));

        assertEquals(List.of("apple", "zebra"),
                fused.stream().map(FusedCandidate::productId).toList());
    }

    @Test
    @DisplayName("The same input in a different source order gives the same output, bit for bit")
    void fusionIsDeterministic() {
        // Floating-point addition is not associative, so the order the
        // sources are summed in could otherwise change the result.
        Map<Candidate.Source, List<SourceCandidate>> one = sources(
                Candidate.Source.POPULARITY, List.of(candidate("a", 1, 9.0),
                        candidate("b", 2, 8.0)),
                Candidate.Source.VISUAL, List.of(candidate("b", 1, 0.9),
                        candidate("a", 2, 0.8)),
                Candidate.Source.BPR, List.of(candidate("a", 1, 2.0)));
        Map<Candidate.Source, List<SourceCandidate>> other = sources(
                Candidate.Source.BPR, List.of(candidate("a", 1, 2.0)),
                Candidate.Source.VISUAL, List.of(candidate("b", 1, 0.9),
                        candidate("a", 2, 0.8)),
                Candidate.Source.POPULARITY, List.of(candidate("a", 1, 9.0),
                        candidate("b", 2, 8.0)));

        List<FusedCandidate> first = fusion.fuse(one);
        List<FusedCandidate> second = fusion.fuse(other);

        for (int i = 0; i < first.size(); i++) {
            assertEquals(first.get(i).productId(), second.get(i).productId());
            assertEquals(Double.doubleToRawLongBits(first.get(i).fusedScore()),
                    Double.doubleToRawLongBits(second.get(i).fusedScore()),
                    "fused score for " + first.get(i).productId() + " depends on source order");
        }
    }

    // ---------------------------------------------------------------- helpers

    private static SourceCandidate candidate(String productId, int rank, double score) {
        return new SourceCandidate(productId, rank, score);
    }

    private static Map<Candidate.Source, List<SourceCandidate>> sources(Object... pairs) {
        Map<Candidate.Source, List<SourceCandidate>> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            @SuppressWarnings("unchecked")
            List<SourceCandidate> candidates = (List<SourceCandidate>) pairs[i + 1];
            map.put((Candidate.Source) pairs[i], candidates);
        }
        return map;
    }
}
