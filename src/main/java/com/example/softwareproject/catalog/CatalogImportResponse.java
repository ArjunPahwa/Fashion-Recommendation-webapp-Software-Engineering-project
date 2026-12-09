package com.example.softwareproject.catalog;

/**
 * What an administrator is told after a catalogue import.
 *
 * A separate record from CatalogImporter.ImportSummary on purpose, even though
 * the fields currently match. The summary is what the service reports to its
 * caller; this is the published shape of an HTTP response. Returning the
 * service's own type would make any internal change to what the importer
 * reports a silent change to the API contract.
 */
public record CatalogImportResponse(
        int productsRead, int productsWritten, int vectorsLoaded) {

    static CatalogImportResponse from(CatalogImporter.ImportSummary summary) {
        return new CatalogImportResponse(
                summary.productsRead(), summary.productsWritten(), summary.vectorsLoaded());
    }
}
