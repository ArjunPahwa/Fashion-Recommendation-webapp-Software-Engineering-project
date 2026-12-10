package com.example.softwareproject.scheduling;

import com.example.softwareproject.catalog.CatalogImporter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/** Re-reads products, popularity counts and vectors (section 11.1). */
@Component
class CatalogueImportJob implements Job {

    private final CatalogImporter importer;
    private final Path fixtures;

    CatalogueImportJob(CatalogImporter importer, @Value("${app.catalog.fixtures}") String fixtures) {
        this.importer = importer;
        this.fixtures = Path.of(fixtures);
    }

    @Override
    public String name() {
        return "CATALOGUE_IMPORT";
    }

    @Override
    public int run() {
        return importer.importFrom(fixtures).productsWritten();
    }
}
