package com.example.softwareproject.customer;

import org.springframework.stereotype.Service;

import java.nio.file.Path;

/**
 * Imports customers, their purchase history and their profile vectors from
 * the fixtures scripts/build_fixtures.py produces.
 *
 * Stories S-07 and S-27.
 */
@Service
public class CustomerImporter {

    public ImportSummary importFrom(Path directory) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    public record ImportSummary(
            int customersWritten, int interactionsWritten, int profilesWritten,
            int interactionsSkipped) {
    }
}
