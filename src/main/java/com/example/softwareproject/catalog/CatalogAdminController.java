package com.example.softwareproject.catalog;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;

/**
 * Triggering a catalogue import. Administrators only, by the /api/admin/**
 * rule in SecurityConfiguration.
 *
 * An endpoint rather than a startup hook on purpose. The fixtures are rebuilt
 * by a script outside the application, so an import is an operator action with
 * a moment of its own; running it at startup would couple the application's
 * ability to boot to the presence of 15 MB of files it cannot regenerate.
 *
 * The directory is configuration, never a request parameter. Taking a path
 * from the caller would be an arbitrary file read, administrator or not.
 *
 * Story S-05.
 */
@RestController
@RequestMapping("/api/admin/catalog")
public class CatalogAdminController {

    private final CatalogImporter importer;
    private final Path fixtures;

    CatalogAdminController(CatalogImporter importer,
                           @Value("${app.catalog.fixtures}") String fixtures) {
        this.importer = importer;
        this.fixtures = Path.of(fixtures);
    }

    @PostMapping("/import")
    public CatalogImportResponse importCatalog() {
        try {
            return CatalogImportResponse.from(importer.importFrom(fixtures));
        } catch (IllegalStateException e) {
            // Translated rather than left to propagate. IllegalStateException
            // is too general a type to be given one HTTP meaning across the
            // whole application, so it is narrowed here, where it has exactly
            // one cause: the fixtures are missing or inconsistent.
            throw new CatalogImportException(e.getMessage(), e);
        }
    }
}
