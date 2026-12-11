package com.example.softwareproject.customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer")
public class Customer {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CustomerRole role;

    @Column(name = "source_customer_id")
    private String sourceCustomerId;

    /**
     * What the customer said about themselves during onboarding, as distinct
     * from what the system infers from their behaviour. Null means they
     * skipped it or declined — a meaningful value, because the policy engine
     * treats a condition on a null field as false, so a policy boosting a
     * stated colour leaves these customers alone rather than matching them.
     */
    @Column(name = "preferred_colour")
    private String preferredColour;

    @Column(name = "preferred_product_group")
    private String preferredProductGroup;

    /** Stated by the customer (V11); null for every imported customer. */
    @Column(name = "shopping_for")
    private String shoppingFor;

    private Integer age;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Customer() {
    }

    Customer(UUID id, String email, String passwordHash, CustomerRole role) {
        this.id = id;
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public CustomerRole getRole() {
        return role;
    }

    public String getSourceCustomerId() {
        return sourceCustomerId;
    }

    public String getPreferredColour() {
        return preferredColour;
    }

    public String getPreferredProductGroup() {
        return preferredProductGroup;
    }

    /** One of the five index groups, or null if the customer has not said. */
    public String getShoppingFor() {
        return shoppingFor;
    }

    /** Null if the customer has not said. */
    public Integer getAge() {
        return age;
    }

    /**
     * Blank becomes null rather than an empty string. The two are not the
     * same to the policy engine: a condition on null is false, a condition on
     * "" could match.
     */
    void statePreferences(String preferredColour, String preferredProductGroup) {
        this.preferredColour = blankToNull(preferredColour);
        this.preferredProductGroup = blankToNull(preferredProductGroup);
    }

    void stateShoppingFor(String shoppingFor) {
        this.shoppingFor = shoppingFor;
    }

    /** The customer's age as stated, or as the dataset records it on import. */
    void recordAge(Integer age) {
        this.age = age;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * A customer brought in from the research dataset.
     *
     * The dataset's own identifier is kept in source_customer_id rather than
     * used as the key, so imported history can be joined to an account
     * without the dataset's identifier becoming the application's.
     */
    static Customer imported(String sourceCustomerId, String email, String passwordHash) {
        Customer customer = new Customer(
                UUID.randomUUID(), email, passwordHash, CustomerRole.CUSTOMER);
        customer.sourceCustomerId = sourceCustomerId;
        return customer;
    }

    /** Turns an imported row into an account that can actually sign in. */
    void makeSignInAccount(String email, String passwordHash) {
        this.email = email;
        this.passwordHash = passwordHash;
    }

    static Customer register(String email, String passwordHash) {
        return new Customer(UUID.randomUUID(), email, passwordHash, CustomerRole.CUSTOMER);
    }

    /**
     * Only the seeder reaches this, through CustomerAdminFactory. Registration
     * cannot produce an ADMIN: the role is not taken from any request.
     */
    static Customer createAdmin(String email, String passwordHash) {
        return new Customer(UUID.randomUUID(), email, passwordHash, CustomerRole.ADMIN);
    }
}
