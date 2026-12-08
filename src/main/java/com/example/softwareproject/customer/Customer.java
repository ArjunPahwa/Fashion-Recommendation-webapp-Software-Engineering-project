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
