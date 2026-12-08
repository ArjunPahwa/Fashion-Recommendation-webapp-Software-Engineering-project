package com.example.softwareproject.orchestration;

import com.example.softwareproject.catalog.ProductVectors;
import com.example.softwareproject.policy.Candidate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Products nearest the customer's profile vector.
 *
 * Brute force over the whole catalogue. A scan of 4,982 products at 768
 * dimensions measures 2.29 ms at the median, against a 500 ms p95 budget, so
 * an approximate index would optimise something that is not a cost. That
 * measurement is what replaces FAISS here rather than an assertion.
 *
 * Story S-29.
 */
@Component
public class VisualCandidateSource implements CandidateSource {

    @Override
    public Candidate.Source source() {
        return Candidate.Source.VISUAL;
    }

    @Override
    public List<SourceCandidate> retrieve(RetrievalRequest request) {
        float[] query = request.profileVector();
        ProductVectors vectors = request.vectors();
        if (query == null || vectors == null || vectors.size() == 0 || request.limit() <= 0) {
            // No profile means a customer who has not interacted yet. An
            // empty source, not an arbitrary one: the orchestrator carries on
            // with popularity, which is what proposal section 5.2 describes
            // for a new customer.
            return List.of();
        }

        List<Scored> scored = new ArrayList<>(vectors.size());
        for (int row = 0; row < vectors.size(); row++) {
            scored.add(new Scored(vectors.ids().get(row),
                    similarity(query, vectors.vectorAt(row))));
        }

        // Ties broken by product id. Without it the order of equally similar
        // products would follow their position in the vector file, so
        // rebuilding the fixtures could change what a customer is shown
        // without anything in the system having changed.
        scored.sort(Comparator.comparingDouble(Scored::score).reversed()
                .thenComparing(Scored::productId));

        int size = Math.min(request.limit(), scored.size());
        List<SourceCandidate> candidates = new ArrayList<>(size);
        for (int position = 0; position < size; position++) {
            Scored entry = scored.get(position);
            candidates.add(new SourceCandidate(
                    entry.productId(), position + 1, entry.score()));
        }
        return List.copyOf(candidates);
    }

    /**
     * Cosine similarity, which here is a plain dot product: the research
     * pipeline wrote the embeddings L2-normalised, and RealCatalogImportTest
     * asserts that they still are, so there is nothing to divide by.
     *
     * Accumulated in double. The vectors are float32 and 768 terms of float
     * addition lose enough precision to reorder products that are close
     * together.
     */
    private static double similarity(float[] query, float[] candidate) {
        double dot = 0.0;
        for (int d = 0; d < candidate.length; d++) {
            dot += (double) query[d] * candidate[d];
        }
        return dot;
    }

    private record Scored(String productId, double score) {
    }
}
