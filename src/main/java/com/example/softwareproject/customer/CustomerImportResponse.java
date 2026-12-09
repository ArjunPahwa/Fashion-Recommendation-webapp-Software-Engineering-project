package com.example.softwareproject.customer;

/**
 * What an administrator is told after a customer import.
 *
 * Separate from CustomerImporter.ImportSummary for the reason given in
 * CatalogImportResponse: a service's reporting type is not an API contract.
 */
public record CustomerImportResponse(
        int customersWritten, int interactionsWritten, int profilesWritten,
        int interactionsSkipped, int bprCandidatesWritten) {

    static CustomerImportResponse from(CustomerImporter.ImportSummary summary) {
        return new CustomerImportResponse(
                summary.customersWritten(), summary.interactionsWritten(),
                summary.profilesWritten(), summary.interactionsSkipped(),
                summary.bprCandidatesWritten());
    }
}
