package com.example.softwareproject.orchestration;

import com.example.softwareproject.catalog.ProductVectors;
import com.example.softwareproject.policy.Candidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The visual candidate source: products nearest the customer's profile
 * vector, by cosine similarity.
 *
 * Plain unit tests, no Spring and no database. The vectors are already
 * L2-normalised by the research pipeline, so cosine similarity is a dot
 * product and nothing needs normalising per request.
 *
 * Story S-29.
 */
class VisualCandidateSourceTest {

    private static final int DIMENSIONS = 768;

    private final VisualCandidateSource source = new VisualCandidateSource();

    @Test
    @DisplayName("It is the visual source")
    void identifiesItself() {
        assertEquals(Candidate.Source.VISUAL, source.source());
    }

    @Test
    @DisplayName("The nearest products come back first, ranked from one")
    void nearestFirst() {
        // Query points mostly along dimension 0, a little along 1.
        float[] query = direction(0.8f, 0.6f);
        ProductVectors vectors = vectorsOf(
                "along-0", direction(1.0f, 0.0f),
                "along-1", direction(0.0f, 1.0f),
                "opposite", direction(-1.0f, 0.0f));

        List<SourceCandidate> candidates = source.retrieve(
                new RetrievalRequest(query, vectors, 3));

        assertEquals(List.of("along-0", "along-1", "opposite"),
                candidates.stream().map(SourceCandidate::productId).toList());
        assertEquals(1, candidates.get(0).rank());
        assertEquals(2, candidates.get(1).rank());
        assertEquals(0.8, candidates.get(0).score(), 1e-5);
        assertEquals(0.6, candidates.get(1).score(), 1e-5);
    }

    @Test
    @DisplayName("Only the requested number come back")
    void respectsTheLimit() {
        ProductVectors vectors = vectorsOf(
                "a", direction(1.0f, 0.0f),
                "b", direction(0.9f, 0.436f),
                "c", direction(0.0f, 1.0f));

        assertEquals(2, source.retrieve(
                new RetrievalRequest(direction(1.0f, 0.0f), vectors, 2)).size());
    }

    @Test
    @DisplayName("A limit beyond the catalogue returns the whole catalogue")
    void limitBeyondCatalogue() {
        ProductVectors vectors = vectorsOf("a", direction(1.0f, 0.0f));

        assertEquals(1, source.retrieve(
                new RetrievalRequest(direction(1.0f, 0.0f), vectors, 50)).size());
    }

    @Test
    @DisplayName("Equally similar products are ordered by id, not by catalogue position")
    void tiesAreBrokenByProductId() {
        // Two identical vectors. Without an explicit tie-break the order would
        // depend on which row they occupy in the vector file, so rebuilding
        // the fixtures could silently change what a customer is shown.
        ProductVectors vectors = vectorsOf(
                "zebra", direction(1.0f, 0.0f),
                "apple", direction(1.0f, 0.0f));

        List<SourceCandidate> candidates = source.retrieve(
                new RetrievalRequest(direction(1.0f, 0.0f), vectors, 2));

        assertEquals(List.of("apple", "zebra"),
                candidates.stream().map(SourceCandidate::productId).toList());
    }

    @Test
    @DisplayName("A customer with no profile gets no visual candidates")
    void noProfileNoCandidates() {
        // Cold start before onboarding. An empty source rather than an
        // arbitrary one: the orchestrator carries on with popularity, which
        // is the behaviour proposal section 5.2 describes.
        ProductVectors vectors = vectorsOf("a", direction(1.0f, 0.0f));

        assertTrue(source.retrieve(new RetrievalRequest(null, vectors, 10)).isEmpty());
    }

    @Test
    @DisplayName("An empty catalogue gives no candidates rather than failing")
    void emptyCatalogue() {
        assertTrue(source.retrieve(new RetrievalRequest(
                direction(1.0f, 0.0f), ProductVectors.of(List.of(), new float[0][]), 10))
                .isEmpty());
    }

    @Test
    @DisplayName("Scores are the cosine similarity, so they sit between minus one and one")
    void scoresAreCosines() {
        ProductVectors vectors = vectorsOf(
                "same", direction(1.0f, 0.0f),
                "opposite", direction(-1.0f, 0.0f));

        List<SourceCandidate> candidates = source.retrieve(
                new RetrievalRequest(direction(1.0f, 0.0f), vectors, 2));

        assertEquals(1.0, candidates.get(0).score(), 1e-5);
        assertEquals(-1.0, candidates.get(1).score(), 1e-5);
    }

    @Test
    @DisplayName("The same request twice gives the same answer, bit for bit")
    void retrievalIsDeterministic() {
        ProductVectors vectors = vectorsOf(
                "a", direction(0.6f, 0.8f),
                "b", direction(0.8f, 0.6f),
                "c", direction(0.7071f, 0.7071f));
        RetrievalRequest request = new RetrievalRequest(direction(1.0f, 0.0f), vectors, 3);

        List<SourceCandidate> first = source.retrieve(request);
        List<SourceCandidate> second = source.retrieve(request);

        for (int i = 0; i < first.size(); i++) {
            assertEquals(first.get(i).productId(), second.get(i).productId());
            assertEquals(Double.doubleToRawLongBits(first.get(i).score()),
                    Double.doubleToRawLongBits(second.get(i).score()),
                    "score for " + first.get(i).productId() + " differs between calls");
        }
    }

    // ---------------------------------------------------------------- helpers

    /** A unit vector in the plane of the first two dimensions. */
    private static float[] direction(float first, float second) {
        float[] vector = new float[DIMENSIONS];
        vector[0] = first;
        vector[1] = second;
        return vector;
    }

    private static ProductVectors vectorsOf(Object... idsAndVectors) {
        List<String> ids = new ArrayList<>();
        float[][] rows = new float[idsAndVectors.length / 2][];
        for (int i = 0; i < idsAndVectors.length; i += 2) {
            ids.add((String) idsAndVectors[i]);
            rows[i / 2] = (float[]) idsAndVectors[i + 1];
        }
        return ProductVectors.of(ids, rows);
    }
}
