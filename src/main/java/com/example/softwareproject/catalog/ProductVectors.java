package com.example.softwareproject.catalog;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    public static final int DIMENSIONS = 768;

    private final List<String> ids;
    private final Map<String, Integer> rowById;
    private final float[][] vectors;

    private ProductVectors(List<String> ids, Map<String, Integer> rowById, float[][] vectors) {
        this.ids = ids;
        this.rowById = rowById;
        this.vectors = vectors;
    }

    /**
     * Reads rows x 768 little-endian float32 and ties each row to the id at
     * the same position.
     *
     * Every failure here is an IllegalStateException naming the file, because
     * each one means the fixtures are inconsistent and the application must
     * not start with a catalogue whose vectors belong to different products.
     */
    /**
     * Builds the vectors directly, without a file.
     *
     * The file is the only source in production, but tests of anything that
     * consumes vectors should not have to write 768 floats to disk to get
     * one. Same validation as load: ids and rows must agree, and an id cannot
     * appear twice.
     */
    public static ProductVectors of(List<String> productIds, float[][] rows) {
        if (productIds.size() != rows.length) {
            throw new IllegalStateException(
                    productIds.size() + " ids against " + rows.length + " vectors");
        }
        Map<String, Integer> rowById = indexOf(productIds);
        for (int row = 0; row < rows.length; row++) {
            if (rows[row].length != DIMENSIONS) {
                throw new IllegalStateException(
                        "Vector at row " + row + " has " + rows[row].length
                                + " dimensions, expected " + DIMENSIONS);
            }
        }
        return new ProductVectors(List.copyOf(productIds), Map.copyOf(rowById), rows);
    }

    private static Map<String, Integer> indexOf(List<String> productIds) {
        Map<String, Integer> rowById = new HashMap<>(productIds.size() * 2);
        for (int row = 0; row < productIds.size(); row++) {
            Integer previous = rowById.put(productIds.get(row), row);
            if (previous != null) {
                throw new IllegalStateException(
                        "Product " + productIds.get(row) + " appears at rows "
                                + previous + " and " + row + " of the catalogue; "
                                + "one of them would shadow the other's vector");
            }
        }
        return rowById;
    }

    public static ProductVectors load(List<String> productIds, Path vectorFile) {
        if (!Files.exists(vectorFile)) {
            throw new IllegalStateException(
                    "Vector file " + vectorFile + " does not exist; "
                            + "run scripts/build_fixtures.py");
        }

        Map<String, Integer> rowById = indexOf(productIds);

        byte[] bytes;
        try {
            bytes = Files.readAllBytes(vectorFile);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + vectorFile, e);
        }

        long bytesPerVector = (long) DIMENSIONS * Float.BYTES;
        long expected = productIds.size() * bytesPerVector;
        if (bytes.length != expected) {
            throw new IllegalStateException(
                    vectorFile.getFileName() + " holds " + bytes.length + " bytes, but "
                            + productIds.size() + " products at " + DIMENSIONS
                            + " dimensions need " + expected
                            + ". The catalogue and the vectors were built from different runs");
        }

        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[][] vectors = new float[productIds.size()][];
        for (int row = 0; row < productIds.size(); row++) {
            float[] vector = new float[DIMENSIONS];
            for (int dimension = 0; dimension < DIMENSIONS; dimension++) {
                vector[dimension] = buffer.getFloat();
            }
            vectors[row] = vector;
        }

        return new ProductVectors(List.copyOf(productIds), Map.copyOf(rowById), vectors);
    }

    public int size() {
        return vectors.length;
    }

    public int dimensions() {
        return DIMENSIONS;
    }

    public List<String> ids() {
        return ids;
    }

    /**
     * The vector at a row. Used by the brute-force scan, which walks every row
     * once and has no use for a map lookup per product.
     */
    public float[] vectorAt(int row) {
        return vectors[row];
    }

    public Optional<float[]> vectorFor(String productId) {
        Integer row = rowById.get(productId);
        return row == null ? Optional.empty() : Optional.of(vectors[row]);
    }
}
