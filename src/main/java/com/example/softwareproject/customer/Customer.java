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
