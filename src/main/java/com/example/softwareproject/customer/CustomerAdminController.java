package com.example.softwareproject.customer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;

/**
 * Triggering a customer import. Administrators only, by the /api/admin/**
 * rule in SecurityConfiguration.
 *
 * Reads the same fixtures directory as the catalogue import, and for the same
 * reason the path is configuration rather than a request parameter.
 */
@RestController
@RequestMapping("/api/admin/customers")
public class CustomerAdminController {

    private final CustomerImporter importer;
    private final Path fixtures;

    CustomerAdminController(CustomerImporter importer,
                            @Value("${app.catalog.fixtures}") String fixtures) {
        this.importer = importer;
        this.fixtures = Path.of(fixtures);
    }

    @PostMapping("/import")
    public CustomerImportResponse importCustomers() {
        return CustomerImportResponse.from(importer.importFrom(fixtures));
    }
}
