package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.CatalogImporter;
import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.catalog.ProductNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What a signed-in customer does, and its effect on their profile.
 *
 * Every interaction recomputes the profile from the customer's whole history.
 * Proposal section 5.4 calls for incremental updates; recomputing reaches the
 * same answer more simply, and at these volumes — tens of interactions per
 * customer — it is a few hundred multiply-adds. It also keeps one definition
 * of what a profile is, rather than a batch definition and an incremental one
 * that must agree.
 *
 * Stories S-08, S-09 and S-28.
 */
@Service
public class CustomerActivityService {

    private final CustomerRepository customers;
    private final InteractionRepository interactions;
    private final CustomerProfileRepository profiles;
    private final CatalogQueries catalogue;
    private final CatalogImporter catalog;
    private final ProfileCalculator calculator;

    CustomerActivityService(CustomerRepository customers, InteractionRepository interactions,
                            CustomerProfileRepository profiles, CatalogQueries catalogue,
                            CatalogImporter catalog) {
        this.customers = customers;
        this.interactions = interactions;
        this.profiles = profiles;
        this.catalogue = catalogue;
        this.catalog = catalog;
        this.calculator = new ProfileCalculator(ProfileWeights.defaults());
    }

    @Transactional
    public void record(UUID customerId, String productId, InteractionKind kind) {
        if (!catalogue.exists(productId)) {
            throw new ProductNotFoundException(productId);
        }
        interactions.save(new Interaction(customerId, productId, kind));
        recomputeProfile(customerId);
    }

    @Transactional(readOnly = true)
    public List<String> wishlist(UUID customerId) {
        // A product can be wishlisted more than once — nothing stops a client
        // posting twice — so the list is de-duplicated, keeping the most
        // recent occurrence, which is the order the query already returns.
        return new ArrayList<>(new LinkedHashSet<>(
                interactions.findByCustomerIdAndKindOrderByOccurredAtDesc(
                                customerId, InteractionKind.WISHLIST).stream()
                        .map(Interaction::getProductId)
                        .toList()));
    }

    @Transactional
    public void removeFromWishlist(UUID customerId, String productId) {
        interactions.deleteByCustomerIdAndProductIdAndKind(
                customerId, productId, InteractionKind.WISHLIST);
        recomputeProfile(customerId);
    }

    @Transactional(readOnly = true)
    public PreferencesResponse preferences(UUID customerId) {
        return PreferencesResponse.of(require(customerId));
    }

    @Transactional
    public PreferencesResponse setPreferences(UUID customerId, PreferencesRequest request) {
        Customer customer = require(customerId);
        customer.statePreferences(request.preferredColour(), request.preferredProductGroup());
        return PreferencesResponse.of(customers.save(customer));
    }

    /**
     * Recomputes every stored profile at the current time.
     *
     * @return how many customers were reconciled
     */
    @Transactional
    public int reconcileProfiles() {
        // Every customer, not only those with a profile: a customer whose
        // history has become usable without a profile being written, or whose
        // profile no longer has history behind it, is drift as well.
        List<UUID> ids = customers.findAll().stream().map(Customer::getId).toList();
        ids.forEach(this::recomputeProfile);
        return ids.size();
    }

    /**
     * Rebuilds the profile from everything the customer has done.
     *
     * A customer with nothing usable left gets no row rather than a vector of
     * zeros, which is also what happens when the last wishlisted product is
     * removed.
     */
    private void recomputeProfile(UUID customerId) {
        // The delete above is queued in the persistence context; the profile
        // must be computed from what the database will actually hold, so the
        // pending changes are flushed before the history is read back. The
        // same ordering problem as defect 10, one layer up.
        interactions.flush();

        List<CustomerInteraction> history = interactions.findByCustomerId(customerId).stream()
                .map(interaction -> new CustomerInteraction(
                        interaction.getProductId(), interaction.getKind(),
                        interaction.getOccurredAt()))
                .toList();

        Optional<float[]> vector =
                calculator.compute(history, catalog.vectors(), Instant.now());

        if (vector.isEmpty()) {
            profiles.findById(customerId).ifPresent(profiles::delete);
            return;
        }
        CustomerProfile profile = profiles.findById(customerId).orElse(null);
        if (profile == null) {
            profiles.save(new CustomerProfile(customerId, vector.get(), history.size()));
        } else {
            profile.update(vector.get(), history.size());
            profiles.save(profile);
        }
    }

    private Customer require(UUID customerId) {
        return customers.findById(customerId).orElseThrow(
                () -> new IllegalStateException(
                        "The token names customer " + customerId + ", which does not exist"));
    }
}
