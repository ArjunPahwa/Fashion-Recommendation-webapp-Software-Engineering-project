package com.example.softwareproject.explanation;

import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.catalog.ProductNotFoundException;
import com.example.softwareproject.catalog.ProductResponse;
import com.example.softwareproject.customer.CustomerContextQueries;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Explanations for a customer and an ordered list of products: builds the
 * evidence from the database and hands it to ExplanationRequests, which
 * never waits for the model.
 */
@Service
public class ExplanationService {

    private final CatalogQueries catalogue;
    private final CustomerContextQueries customers;
    private final ExplanationRequests requests;

    ExplanationService(CatalogQueries catalogue, CustomerContextQueries customers, ExplanationRequests requests) {
        this.catalogue = catalogue;
        this.customers = customers;
        this.requests = requests;
    }

    /** Starts generation if needed and returns at once. */
    public ExplanationRequests.Status start(UUID customerId, List<String> productIds) {
        return requests.request(customerId, evidence(customerId, productIds));
    }

    /** Starts generation if needed, and returns the result if it is ready. */
    public Optional<ExplanationResult> fetch(UUID customerId, List<String> productIds) {
        List<Evidence> evidence = evidence(customerId, productIds);
        requests.request(customerId, evidence);
        return requests.ready(customerId, evidence);
    }

    private List<Evidence> evidence(UUID customerId, List<String> productIds) {
        List<ProductResponse> recommended = catalogue.byIds(productIds);
        if (recommended.size() != new LinkedHashSet<>(productIds).size()) {
            Map<String, ProductResponse> found = new HashMap<>();
            recommended.forEach(product -> found.put(product.id(), product));
            productIds.stream().filter(id -> !found.containsKey(id)).findFirst()
                    .ifPresent(missing -> {
                        throw new ProductNotFoundException(missing);
                    });
        }

        List<String> history = customers.purchaseHistory(customerId);
        Map<String, ProductResponse> purchased = new HashMap<>();
        catalogue.byIds(List.copyOf(new LinkedHashSet<>(history)))
                .forEach(product -> purchased.put(product.id(), product));
        List<ProductResponse> purchases = history.stream()
                .map(purchased::get)
                .filter(java.util.Objects::nonNull)
                .toList();

        return EvidenceBuilder.build(recommended, purchases);
    }
}
