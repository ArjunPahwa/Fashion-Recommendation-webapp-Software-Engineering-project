package com.example.softwareproject.catalog;

import org.springframework.stereotype.Service;

import java.nio.file.Path;

/**
 * Imports the catalogue from the fixtures scripts/build_fixtures.py produces.
 *
 * Story S-05.
 */
@Service
public class CatalogImporter {

    /** Reads products.jsonl and product_vectors.bin from the given directory. */
    public ImportSummary importFrom(Path directory) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    /** The vectors from the most recent import. */
    public ProductVectors vectors() {
        throw new UnsupportedOperationException("not implemented yet");
    }

    public record ImportSummary(int productsRead, int productsWritten, int vectorsLoaded) {
    }
}
