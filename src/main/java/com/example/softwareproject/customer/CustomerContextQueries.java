package com.example.softwareproject.customer;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What the orchestrator needs to know about a customer, in one call.
 *
 * The customer package's repositories stay inside it, per CLAUDE.md section
 * 2; this is its published read surface, as CatalogQueries is the
 * catalogue's. Gathering it in one place also means a recommendation request
 * makes a fixed, countable number of queries rather than a number that grows
 * with however many fields the evaluation context happens to need.
 */
@Service
public class CustomerContextQueries {

    private final CustomerRepository customers;
    private final CustomerProfileRepository profiles;
    private final JdbcTemplate jdbc;

    CustomerContextQueries(CustomerRepository customers, CustomerProfileRepository profiles,
                           JdbcTemplate jdbc) {
        this.customers = customers;
        this.profiles = profiles;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public CustomerContext forCustomer(UUID customerId) {
        Customer customer = customers.findById(customerId).orElse(null);

        Integer interactionCount = jdbc.queryForObject(
                "SELECT count(*) FROM interaction WHERE customer_id = ?",
                Integer.class, customerId);

        Instant lastPurchase = jdbc.queryForObject("""
                SELECT max(occurred_at) FROM interaction
                WHERE customer_id = ? AND kind = 'PURCHASE'
                """, (rs, row) -> rs.getTimestamp(1) == null
                ? null : rs.getTimestamp(1).toInstant(), customerId);

        // The group this customer interacts with most. Ties broken by name so
        // the value does not change between identical requests.
        String topProductGroup = jdbc.query("""
                SELECT p.product_group
                FROM interaction i JOIN product p ON p.id = i.product_id
                WHERE i.customer_id = ? AND p.product_group IS NOT NULL
                GROUP BY p.product_group
                ORDER BY count(*) DESC, p.product_group ASC
                LIMIT 1
                """, rs -> rs.next() ? rs.getString(1) : null, customerId);

        return new CustomerContext(
                interactionCount == null ? 0 : interactionCount,
                lastPurchase == null ? null
                        : (int) ChronoUnit.DAYS.between(lastPurchase, Instant.now()),
                topProductGroup,
                interactionCount == null || interactionCount == 0,
                customer == null ? null : customer.getPreferredColour(),
                customer == null ? null : customer.getPreferredProductGroup(),
                customer == null ? null : customer.getShoppingFor(),
                customer == null ? null : customer.getAge(),
                profiles.findById(customerId).map(CustomerProfile::getVector).orElse(null),
                idsOf(customerId, "PURCHASE"),
                idsOf(customerId, "WISHLIST"));
    }

    /**
     * The product of each of a customer's purchases, one entry per purchase:
     * a product bought twice appears twice. Explanation evidence counts
     * purchases, not distinct products (explanation-validator.md 11.4).
     */
    @Transactional(readOnly = true)
    public List<String> purchaseHistory(UUID customerId) {
        return jdbc.queryForList("""
                SELECT product_id FROM interaction
                WHERE customer_id = ? AND kind = 'PURCHASE'
                ORDER BY occurred_at, id
                """, String.class, customerId);
    }

    private Set<String> idsOf(UUID customerId, String kind) {
        List<String> ids = jdbc.queryForList(
                "SELECT DISTINCT product_id FROM interaction WHERE customer_id = ? AND kind = ?",
                String.class, customerId, kind);
        return new HashSet<>(ids);
    }

    /**
     * Everything one recommendation request needs about one customer.
     *
     * profileVector is null for a customer who has never interacted — the
     * visual source then returns nothing rather than inventing a query.
     */
    public record CustomerContext(
            int interactionCount,
            Integer daysSinceLastPurchase,
            String topProductGroup,
            boolean isNew,
            String preferredColour,
            String preferredProductGroup,
            String shoppingFor,
            Integer age,
            float[] profileVector,
            Set<String> purchasedProductIds,
            Set<String> wishlistedProductIds) {

        public Optional<float[]> profile() {
            return Optional.ofNullable(profileVector);
        }
    }
}
