package com.example.softwareproject.catalog;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.example.softwareproject.common.ImportLock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Imports the catalogue from the fixtures scripts/build_fixtures.py produces.
 *
 * Two files that have to agree: products.jsonl, one product per line sorted by
 * id, and product_vectors.bin, one 768-float row per product in that same
 * order. The vectors are loaded first, before anything is written, so a
 * mismatched pair leaves the catalogue untouched rather than half replaced.
 *
 * JSON Lines rather than CSV because detail_description is free text holding
 * commas, quotation marks and newlines. CSV would need a correct RFC 4180
 * reader, with its own tests, to read one file.
 *
 * Story S-05.
 */
@Service
public class CatalogImporter {

    private static final Logger log = LoggerFactory.getLogger(CatalogImporter.class);

    private static final String PRODUCTS_FILE = "products.jsonl";
    private static final String VECTORS_FILE = "product_vectors.bin";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ProductRepository repository;
    private final JdbcTemplate jdbc;

    private volatile ProductVectors vectors;

    CatalogImporter(ProductRepository repository, JdbcTemplate jdbc) {
        this.repository = repository;
        this.jdbc = jdbc;
    }

    @Transactional
    public ImportSummary importFrom(Path directory) {
        ImportLock.acquireOrRefuse(jdbc, "CATALOGUE_IMPORT");
        Path productsFile = directory.resolve(PRODUCTS_FILE);
        Path vectorFile = directory.resolve(VECTORS_FILE);

        if (!Files.exists(productsFile)) {
            throw new IllegalStateException(
                    "Catalogue file " + productsFile + " does not exist; "
                            + "run scripts/build_fixtures.py");
        }

        List<Map<String, Object>> rows = readProducts(productsFile);
        List<String> ids = rows.stream().map(row -> text(row, "id")).toList();

        // Before any write: an import that cannot complete must not leave a
        // catalogue whose vectors belong to different products.
        ProductVectors loaded = ProductVectors.load(ids, vectorFile);

        List<Product> products = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            String id = text(row, "id");
            Product product = repository.findById(id)
                    .orElseGet(() -> new Product(id, text(row, "name")));
            product.setName(text(row, "name"));
            product.setProductType(text(row, "product_type"));
            product.setProductGroup(text(row, "product_group"));
            product.setColourGroup(text(row, "colour_group"));
            product.setDepartment(text(row, "department"));
            product.setIndexGroup(text(row, "index_group"));
            product.setDetailDescription(text(row, "detail_description"));
            product.setPurchaseCount(number(row, "purchase_count"));
            products.add(product);
        }

        repository.saveAll(products);
        this.vectors = loaded;

        log.info("Imported {} products with {} vectors from {}",
                products.size(), loaded.size(), directory);

        return new ImportSummary(rows.size(), products.size(), loaded.size());
    }

    /**
     * The vectors if an import has run, otherwise null.
     *
     * Separate from vectors() because a caller that can carry on without them
     * should not have to catch an exception to find that out. The visual
     * source is such a caller: no vectors means it returns nothing, which the
     * orchestrator already treats as normal.
     */
    public ProductVectors vectorsOrNull() {
        return vectors;
    }

    /** The vectors from the most recent import. */
    public ProductVectors vectors() {
        ProductVectors current = vectors;
        if (current == null) {
            throw new IllegalStateException("No catalogue has been imported yet");
        }
        return current;
    }

    private static List<Map<String, Object>> readProducts(Path file) {
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Stream<String> lines = Files.lines(file, StandardCharsets.UTF_8)) {
            int number = 0;
            for (String line : (Iterable<String>) lines::iterator) {
                number++;
                if (line.isBlank()) {
                    continue;
                }
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> row = JSON.readValue(line, Map.class);
                    rows.add(row);
                } catch (Exception e) {
                    // Named line, because in a 4,982-line file "invalid JSON"
                    // without a position is not an actionable message.
                    throw new IllegalStateException(
                            "Line " + number + " of " + file.getFileName()
                                    + " is not valid JSON", e);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + file, e);
        }
        if (rows.isEmpty()) {
            throw new IllegalStateException(file.getFileName() + " holds no products");
        }
        return rows;
    }

    /**
     * Blank becomes null rather than an empty string.
     *
     * The fixture script writes "" for an attribute the dataset does not have,
     * and the two are not the same to the policy engine: EXISTS is true for an
     * empty string and false for null, so storing "" would make a rule match
     * on an attribute that is not there.
     */
    private static String text(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private static int number(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value instanceof Number count) {
            return count.intValue();
        }
        throw new IllegalStateException(
                "Product " + row.get("id") + " has a non-numeric " + key + ": " + value);
    }

    public record ImportSummary(int productsRead, int productsWritten, int vectorsLoaded) {
    }
}
