package com.example.softwareproject.catalog;

import com.example.softwareproject.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The real fixtures, when they are present.
 *
 * Skipped rather than failed when data/artifacts is empty, which is the case
 * on CI and on a fresh clone: the H&M dataset cannot be committed, so the
 * files are rebuilt locally by scripts/build_fixtures.py. A skipped test is an
 * honest report of "not checked here"; a test that cannot run and is simply
 * absent would let a real import break unnoticed.
 *
 * What it adds over CatalogImportIntegrationTest is the only thing synthetic
 * fixtures cannot give: that the files the script actually produces are the
 * files this code actually reads.
 */
class RealCatalogImportTest extends AbstractIntegrationTest {

    private static final Path ARTIFACTS = Path.of("data", "artifacts");
    private static final int EXPECTED_PRODUCTS = 4982;
    private static final int DIMENSIONS = 768;

    @Autowired
    private CatalogImporter importer;

    @Autowired
    private ProductRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("The real catalogue imports, with its ids and popularity intact")
    void realCatalogueImports() {
        assumeTrue(Files.exists(ARTIFACTS.resolve("products.jsonl")),
                "data/artifacts not built; run scripts/build_fixtures.py");
        assumeTrue(Files.exists(ARTIFACTS.resolve("product_vectors.bin")),
                "data/artifacts not built; run scripts/build_fixtures.py");

        jdbc.update("DELETE FROM product");

        CatalogImporter.ImportSummary summary = importer.importFrom(ARTIFACTS);

        assertEquals(EXPECTED_PRODUCTS, summary.productsRead());
        assertEquals(EXPECTED_PRODUCTS, repository.count());
        assertEquals(EXPECTED_PRODUCTS, summary.vectorsLoaded());
        assertEquals(DIMENSIONS, importer.vectors().dimensions());

        // A known row from the dataset, with the zero-padded id that a numeric
        // read would destroy.
        Product strapTop = repository.findById("0108775015").orElseThrow();
        assertEquals("Garment Upper body", strapTop.getProductGroup());
        assertTrue(strapTop.getPurchaseCount() > 0);

        // Every product has a vector; the two files agree row for row.
        assertTrue(importer.vectors().vectorFor("0108775015").isPresent());

        // The embeddings are L2-normalised, which is what lets the visual
        // source use a plain dot product as cosine similarity. If a rebuild
        // ever changed that, every similarity score would silently shift.
        float[] vector = importer.vectors().vectorFor("0108775015").orElseThrow();
        double norm = 0.0;
        for (float value : vector) {
            norm += (double) value * value;
        }
        assertEquals(1.0, Math.sqrt(norm), 1e-4, "vectors must be L2-normalised");
    }
}
