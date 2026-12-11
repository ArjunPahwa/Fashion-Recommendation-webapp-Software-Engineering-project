package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.CatalogImporter;
import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.catalog.ProductNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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

    private static final Logger log = LoggerFactory.getLogger(CustomerActivityService.class);

    private final CustomerRepository customers;
    private final InteractionRepository interactions;
    private final CustomerProfileRepository profiles;
    private final CatalogQueries catalogue;
    private final CatalogImporter catalog;
    private final ProfileCalculator calculator;
    private final TransactionTemplate perCustomer;

    CustomerActivityService(CustomerRepository customers, InteractionRepository interactions,
                            CustomerProfileRepository profiles, CatalogQueries catalogue,
                            CatalogImporter catalog,
                            PlatformTransactionManager transactions) {
        this.customers = customers;
        this.interactions = interactions;
        this.profiles = profiles;
        this.catalogue = catalogue;
        this.catalog = catalog;
        this.calculator = new ProfileCalculator(ProfileWeights.defaults());
        this.perCustomer = new TransactionTemplate(transactions);
    }

    @Transactional
    public void record(UUID customerId, String productId, InteractionKind kind) {
        if (!catalogue.exists(productId)) {
            throw new ProductNotFoundException(productId);
        }
        lock(customerId);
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
        lock(customerId);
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
        customer.stateShoppingFor(request.shoppingFor());
        customer.recordAge(request.age());
        return PreferencesResponse.of(customers.save(customer));
    }

    /**
     * Recomputes every stored profile at the current time.
     *
     * One transaction per customer, each taking that customer's lock before
     * reading their history (defect 26, by the author's decision). The run
     * used to be one transaction of about 18 s: an interaction committed
     * mid-run was overwritten by a vector computed without it, a first
     * profile created mid-run made one of two inserts fail and could roll the
     * whole run back, and every interaction waited for the commit. Now the
     * two writers queue per customer for milliseconds.
     *
     * A customer that cannot be reconciled is logged and passed over, and the
     * run goes on to the rest (defect 35, by the author's decision). It used
     * to end the run, so a customer that always failed blocked everyone after
     * them every night. At the end, if any failed, the run throws
     * ReconciliationIncompleteException naming them: the scheduler records it
     * as FAILED with that message, so the run is not reported as succeeded and
     * nothing is hidden. The message names each failure's exception type and is
     * capped, giving the first ids and a total (defect 38). A run that cannot
     * reconcile anyone, because no catalogue is loaded, fails at once with
     * that cause instead.
     *
     * Stops early if interrupted, which is how the scheduler abandons an
     * attempt past its time limit; the customers already done stay done.
     *
     * @return how many customers were reconciled
     */
    public int reconcileProfiles() {
        // Every customer, not only those with a profile: a customer whose
        // history has become usable without a profile being written, or whose
        // profile no longer has history behind it, is drift as well.
        // A precondition of the whole run, checked once (defect 38). Without a
        // catalogue in memory, as after a restart before any import, no
        // customer can be reconciled: that is one impossible run with one
        // cause, not a failure per customer with the cause lost.
        catalog.vectors();

        int reconciled = 0;
        Map<UUID, String> failed = new LinkedHashMap<>();
        for (UUID id : customers.findAllIdsInOrder()) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            try {
                reconcile(id);
                reconciled++;
            } catch (RuntimeException e) {
                failed.put(id, e.getClass().getSimpleName());
                log.warn("Profile reconciliation failed for customer {}; continuing", id, e);
            }
        }
        if (!failed.isEmpty()) {
            throw new ReconciliationIncompleteException(reconciled, failed);
        }
        return reconciled;
    }

    /**
     * One customer's profile, recomputed from their whole stored history in a
     * transaction of its own under their lock. The only way a profile is
     * written outside an interaction: reconciliation and the importer both
     * come here (defects 26 and 31), so there is one definition of a profile
     * and one locking rule, not three.
     *
     * @return whether the customer has a profile afterwards
     */
    boolean reconcile(UUID customerId) {
        return Boolean.TRUE.equals(perCustomer.execute(status -> {
            lock(customerId);
            return recomputeProfile(customerId);
        }));
    }

    /**
     * Every write to a customer's profile takes this first, in its own
     * transaction, and holds it to the commit. The history is read after it,
     * so no writer can compute from a history another is still changing.
     */
    private void lock(UUID customerId) {
        customers.lockById(customerId);
    }

    /**
     * Rebuilds the profile from everything the customer has done.
     *
     * A customer with nothing usable left gets no row rather than a vector of
     * zeros, which is also what happens when the last wishlisted product is
     * removed.
     */
    private boolean recomputeProfile(UUID customerId) {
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
            return false;
        }
        CustomerProfile profile = profiles.findById(customerId).orElse(null);
        if (profile == null) {
            profiles.save(new CustomerProfile(customerId, vector.get(), history.size()));
        } else {
            profile.update(vector.get(), history.size());
            profiles.save(profile);
        }
        return true;
    }

    private Customer require(UUID customerId) {
        return customers.findById(customerId).orElseThrow(
                () -> new IllegalStateException(
                        "The token names customer " + customerId + ", which does not exist"));
    }
}
