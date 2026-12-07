package com.example.softwareproject.catalog;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * The product embeddings, held in memory.
 *
 * 4,982 products at 768 float32 is under 15 MB, and a brute-force pass over
 * all of them is about 3.8 million multiply-adds, so there is no case for
 * FAISS or for a vector extension at this size. Measuring that is what
 * justifies the decision in the report rather than asserting it.
 *
 * The vectors are L2-normalised by the research pipeline, so cosine
 * similarity is a plain dot product with no normalisation at query time.
 *
 * The file carries no ids: row order alone ties a vector to a product. That is
 * one fact to keep right rather than two, but it makes a mismatch silent, so
 * load refuses anything it cannot prove consistent.
 */
public final class ProductVectors {

    public static ProductVectors load(List<String> productIds, Path vectorFile) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    public int size() {
        throw new UnsupportedOperationException("not implemented yet");
    }

    public int dimensions() {
        throw new UnsupportedOperationException("not implemented yet");
    }

    public List<String> ids() {
        throw new UnsupportedOperationException("not implemented yet");
    }

    public float[] vectorAt(int row) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    public Optional<float[]> vectorFor(String productId) {
        throw new UnsupportedOperationException("not implemented yet");
    }
}
