package com.example.softwareproject.scheduling;

import com.example.softwareproject.customer.CustomerImporter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/** Re-reads customers, interactions and BPR candidates (section 11.1). */
@Component
class CustomerImportJob implements Job {

    private final CustomerImporter importer;
    private final Path fixtures;

    CustomerImportJob(CustomerImporter importer, @Value("${app.catalog.fixtures}") String fixtures) {
        this.importer = importer;
        this.fixtures = Path.of(fixtures);
    }

    @Override
    public String name() {
        return "CUSTOMER_IMPORT";
    }

    @Override
    public int run() {
        return importer.importFrom(fixtures).customersWritten();
    }
}
