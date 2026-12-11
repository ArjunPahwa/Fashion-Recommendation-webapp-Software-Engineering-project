package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.catalog.ProductResponse;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Chooses the products shown during onboarding: a spread across product
 * groups, in a fixed order so that two requests return the same thing.
 *
 * Drawn from the index group the customer shops for, when they have said
 * (the author's decision, increment 9). Otherwise a Menswear shopper would be
 * shown Ladieswear, like it, and the Menswear policy would then exclude every
 * candidate VISUAL found from those likes. This chooses what a new customer
 * is first shown; the policy remains the only thing that removes products
 * from recommendations.
 */
@Service
public class OnboardingSampler {

    private final CatalogQueries catalogue;
    private final CustomerRepository customers;

    OnboardingSampler(CatalogQueries catalogue, CustomerRepository customers) {
        this.catalogue = catalogue;
        this.customers = customers;
    }

    public List<ProductResponse> sample(UUID customerId) {
        String shoppingFor = customers.findById(customerId)
                .map(Customer::getShoppingFor)
                .orElse(null);
        if (shoppingFor == null) {
            return catalogue.oneProductPerGroup();
        }
        // An empty onboarding screen helps nobody. If the group has nothing
        // to show (a catalogue imported before V11 has no index groups), the
        // whole catalogue is sampled instead.
        List<ProductResponse> own = catalogue.oneProductPerGroupIn(shoppingFor);
        return own.isEmpty() ? catalogue.oneProductPerGroup() : own;
    }
}
