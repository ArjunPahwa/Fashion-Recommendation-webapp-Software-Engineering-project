package com.example.softwareproject.catalog;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The in-memory product vectors.
 *
 * Plain unit tests, no Spring and no database: this class reads a file and
 * holds an array, and the things that can go wrong with it are arithmetic.
 *
 * The file it reads carries no ids — row order alone ties a vector to a
 * product. That is one fact to keep right instead of two, but it means a
 * mismatch is silent unless something checks it, so most of these tests are
 * about the check rather than about the happy path.
 *
 * Story S-30.
 */
class ProductVectorsTest {

    private static final int DIMENSIONS = 768;

    @TempDir
    Path directory;

    @Test
    @DisplayName("A vector is returned for the product whose row it occupies")
    void vectorsAreTiedToProductsByRowOrder() throws IOException {
        Path file = writeVectors(3, index -> index + 0.5f);

        ProductVectors vectors = ProductVectors.load(
                List.of("0000000001", "0000000002", "0000000003"), file);

        assertEquals(3, vectors.size());
        assertEquals(DIMENSIONS, vectors.dimensions());
        assertEquals(0.5f, vectors.vectorFor("0000000001").orElseThrow()[0]);
        assertEquals(1.5f, vectors.vectorFor("0000000002").orElseThrow()[0]);
        assertEquals(2.5f, vectors.vectorFor("0000000003").orElseThrow()[0]);
    }

    @Test
    @DisplayName("Index access and lookup by id agree")
    void indexAccessAgreesWithLookup() throws IOException {
        Path file = writeVectors(2, index -> index + 1.0f);

        ProductVectors vectors = ProductVectors.load(
                List.of("0000000001", "0000000002"), file);

        assertEquals("0000000002", vectors.ids().get(1));
        assertSame(vectors.vectorAt(1), vectors.vectorFor("0000000002").orElseThrow());
    }

    @Test
    @DisplayName("An unknown product has no vector, rather than an exception")
    void unknownProductHasNoVector() throws IOException {
        Path file = writeVectors(1, index -> 1.0f);

        ProductVectors vectors = ProductVectors.load(List.of("0000000001"), file);

        assertTrue(vectors.vectorFor("not-a-product").isEmpty());
    }

    // ------------------------------------------------------------ the checks

    @Test
    @DisplayName("A file holding the wrong number of floats is refused")
    void wrongFileSizeIsRefused() throws IOException {
        // Two rows of vectors, three ids: exactly what a half-finished rebuild
        // of the fixtures would leave behind.
        Path file = writeVectors(2, index -> 1.0f);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> ProductVectors.load(
                        List.of("0000000001", "0000000002", "0000000003"), file));

        assertTrue(thrown.getMessage().contains("3"), thrown.getMessage());
        assertTrue(thrown.getMessage().contains(file.getFileName().toString()),
                thrown.getMessage());
    }

    @Test
    @DisplayName("A file that is not a whole number of vectors is refused")
    void truncatedFileIsRefused() throws IOException {
        Path file = writeVectors(2, index -> 1.0f);
        byte[] whole = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(whole, whole.length - 7));

        assertThrows(IllegalStateException.class,
                () -> ProductVectors.load(List.of("0000000001", "0000000002"), file));
    }

    @Test
    @DisplayName("A missing file is refused with the path in the message")
    void missingFileIsRefused() {
        Path absent = directory.resolve("product_vectors.bin");

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> ProductVectors.load(List.of("0000000001"), absent));

        assertTrue(thrown.getMessage().contains("product_vectors.bin"),
                thrown.getMessage());
    }

    @Test
    @DisplayName("Duplicate ids are refused rather than silently shadowing a row")
    void duplicateIdsAreRefused() throws IOException {
        Path file = writeVectors(2, index -> 1.0f);

        assertThrows(IllegalStateException.class,
                () -> ProductVectors.load(List.of("0000000001", "0000000001"), file));
    }

    // ---------------------------------------------------------------- helper

    private interface FirstValue {
        float of(int row);
    }

    /** Writes rows x 768 little-endian float32, the format the script emits. */
    private Path writeVectors(int rows, FirstValue firstValue) throws IOException {
        ByteBuffer buffer = ByteBuffer
                .allocate(rows * DIMENSIONS * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < rows; row++) {
            buffer.putFloat(firstValue.of(row));
            for (int dimension = 1; dimension < DIMENSIONS; dimension++) {
                buffer.putFloat(0.0f);
            }
        }
        Path file = directory.resolve("product_vectors.bin");
        Files.write(file, buffer.array());
        return file;
    }
}
