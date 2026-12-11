package com.example.softwareproject.catalog;

import com.example.softwareproject.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Story S-05: the catalogue is imported from the fixtures the research
 * pipeline produced.
 *
 * The fixtures are built from the H&M dataset, which is licensed for
 * non-commercial academic use and must not be redistributed, so data/ is
 * gitignored and nothing under it can be committed. A test that read those
 * files would therefore pass here and fail on CI and on any fresh clone.
 * These tests write their own synthetic catalogue into a temporary directory
 * instead: no licensed data in the repository, and the input is controlled
 * precisely enough to assert on it.
 *
 * RealCatalogImportTest covers the actual 4,982-product artifacts, and skips
 * itself when they are absent.
 */
class CatalogImportIntegrationTest extends AbstractIntegrationTest {

    private static final int DIMENSIONS = 768;

    @Autowired
    private CatalogImporter importer;

    @Autowired
    private ProductRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @TempDir
    Path fixtures;

    @BeforeEach
    void clearCatalogue() {
        jdbc.update("DELETE FROM product");
    }

    @Test
    @DisplayName("Products are imported with every attribute the policy engine reads")
    void productsAreImported() throws IOException {
        writeFixtures();

        CatalogImporter.ImportSummary summary = importer.importFrom(fixtures);

        assertEquals(3, summary.productsRead());
        assertEquals(3, summary.productsWritten());
        assertEquals(3, repository.count());

        Product product = repository.findById("0108775015").orElseThrow();
        assertEquals("Strap top", product.getName());
        assertEquals("Vest top", product.getProductType());
        assertEquals("Garment Upper body", product.getProductGroup());
        assertEquals("Black", product.getColourGroup());
        assertEquals("Jersey Basic", product.getDepartment());
        assertEquals("Ladieswear", product.getIndexGroup());
        assertEquals(1234, product.getPurchaseCount());
        assertTrue(product.isAvailable(), "an imported product is available by default");
    }

    @Test
    @DisplayName("A zero-padded id is stored exactly as it appears in the dataset")
    void leadingZerosSurvive() throws IOException {
        // Read as a number anywhere along the way, 0108775015 becomes
        // 108775015 and nothing ever matches the embeddings again. It would
        // look like an empty recommendation rather than an error.
        writeFixtures();

        importer.importFrom(fixtures);

        assertTrue(repository.existsById("0108775015"));
        assertFalse(repository.existsById("108775015"));
    }

    @Test
    @DisplayName("Free text containing commas, quotes and newlines survives the import")
    void awkwardTextSurvives() throws IOException {
        writeFixtures();

        importer.importFrom(fixtures);

        assertEquals("Jersey top, with \"narrow\" straps.\nSoft fabric.",
                repository.findById("0111565001").orElseThrow().getDetailDescription());
    }

    @Test
    @DisplayName("A blank attribute is stored as null, not as an empty string")
    void blankAttributesBecomeNull() throws IOException {
        // The fixture script writes "" for an attribute the dataset lacks, and
        // the two are not the same to the policy engine: EXISTS is true for an
        // empty string and false for null. Storing "" would let a rule match
        // on an attribute that is not there.
        writeProducts("""
                {"id":"0108775015","name":"Strap top","product_type":"Vest top",\
                "product_group":"Garment Upper body","colour_group":"",\
                "department":"Jersey Basic","detail_description":"Jersey top.",\
                "purchase_count":1}
                """);
        writeVectors(1);

        importer.importFrom(fixtures);

        assertNull(repository.findById("0108775015").orElseThrow().getColourGroup());
        assertNull(jdbc.queryForObject(
                "SELECT colour_group FROM product WHERE id = ?", String.class, "0108775015"));
    }

    @Test
    @DisplayName("Importing twice leaves one row per product, with current values")
    void importIsIdempotent() throws IOException {
        writeFixtures();
        importer.importFrom(fixtures);

        // The catalogue is rebuilt with a new popularity figure, as it would be
        // after re-running the fixture script.
        writeProducts("""
                {"id":"0108775015","name":"Strap top","product_type":"Vest top",\
                "product_group":"Garment Upper body","colour_group":"Black",\
                "department":"Jersey Basic","detail_description":"Jersey top.",\
                "purchase_count":9999}
                {"id":"0111565001","name":"Shorts","product_type":"Shorts",\
                "product_group":"Garment Lower body","colour_group":"Blue",\
                "department":"Denim","detail_description":"Denim shorts.",\
                "purchase_count":7}
                {"id":"0111586001","name":"Socks","product_type":"Socks",\
                "product_group":"Socks & Tights","colour_group":"White",\
                "department":"Basics","detail_description":"Cotton socks.",\
                "purchase_count":3}
                """);

        importer.importFrom(fixtures);

        assertEquals(3, repository.count(), "a second import must not duplicate rows");
        assertEquals(9999, repository.findById("0108775015").orElseThrow().getPurchaseCount());
    }

    @Test
    @DisplayName("The vectors are loaded and tied to the imported products")
    void vectorsAreLoaded() throws IOException {
        writeFixtures();

        CatalogImporter.ImportSummary summary = importer.importFrom(fixtures);

        assertEquals(3, summary.vectorsLoaded());
        ProductVectors vectors = importer.vectors();
        assertEquals(3, vectors.size());
        assertEquals(DIMENSIONS, vectors.dimensions());
        assertTrue(vectors.vectorFor("0111586001").isPresent());
    }

    @Test
    @DisplayName("A catalogue and a vector file that disagree are refused, and nothing is written")
    void mismatchedFixturesAreRefused() throws IOException {
        writeFixtures();
        // Three products, two rows of vectors: a half-finished rebuild.
        writeVectors(2);

        assertThrows(IllegalStateException.class, () -> importer.importFrom(fixtures));

        assertEquals(0, repository.count(),
                "an import that cannot complete must leave the catalogue untouched");
    }

    @Test
    @DisplayName("A missing catalogue file is refused with the path in the message")
    void missingFixturesAreRefused() {
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> importer.importFrom(fixtures));

        assertTrue(thrown.getMessage().contains("products.jsonl"), thrown.getMessage());
    }

    // ---------------------------------------------------------------- helpers

    private void writeFixtures() throws IOException {
        writeProducts("""
                {"id":"0108775015","name":"Strap top","product_type":"Vest top",\
                "product_group":"Garment Upper body","colour_group":"Black",\
                "department":"Jersey Basic","index_group":"Ladieswear",\
                "detail_description":"Jersey top.","purchase_count":1234}
                {"id":"0111565001","name":"Shorts","product_type":"Shorts",\
                "product_group":"Garment Lower body","colour_group":"Blue",\
                "department":"Denim",\
                "detail_description":"Jersey top, with \\"narrow\\" straps.\\nSoft fabric.",\
                "purchase_count":12}
                {"id":"0111586001","name":"Socks","product_type":"Socks",\
                "product_group":"Socks & Tights","colour_group":"White",\
                "department":"Basics","detail_description":"Cotton socks.",\
                "purchase_count":3}
                """);
        writeVectors(3);
    }

    private void writeProducts(String jsonLines) throws IOException {
        Files.writeString(fixtures.resolve("products.jsonl"), jsonLines,
                StandardCharsets.UTF_8);
    }

    private void writeVectors(int rows) throws IOException {
        ByteBuffer buffer = ByteBuffer
                .allocate(rows * DIMENSIONS * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < rows; row++) {
            for (int dimension = 0; dimension < DIMENSIONS; dimension++) {
                buffer.putFloat(dimension == 0 ? row + 1.0f : 0.0f);
            }
        }
        Files.write(fixtures.resolve("product_vectors.bin"), buffer.array());
    }
}
