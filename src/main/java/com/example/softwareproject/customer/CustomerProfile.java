package com.example.softwareproject.customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A customer's preference vector.
 *
 * Stored as REAL[] rather than bytea so the value can be read in psql, with a
 * CHECK constraint in migration V1 fixing the length at 768. The constraint
 * matters more than it looks: a mapping that silently stored fewer elements
 * would still produce a readable profile and completely wrong recommendations.
 *
 * A customer with no usable history has no row here at all, rather than a row
 * full of zeros. See ProfileCalculator for why a zero vector is worse than
 * none.
 */
@Entity
@Table(name = "customer_profile")
public class CustomerProfile {

    @Id
    @Column(name = "customer_id")
    private UUID customerId;

    @Column(nullable = false)
    private float[] vector;

    @Column(name = "interaction_count", nullable = false)
    private int interactionCount;

    @Column(name = "last_updated", nullable = false)
    private Instant lastUpdated;

    protected CustomerProfile() {
    }

    CustomerProfile(UUID customerId, float[] vector, int interactionCount) {
        this.customerId = customerId;
        this.vector = vector;
        this.interactionCount = interactionCount;
        this.lastUpdated = Instant.now();
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public float[] getVector() {
        return vector;
    }

    public int getInteractionCount() {
        return interactionCount;
    }

    public Instant getLastUpdated() {
        return lastUpdated;
    }

    void update(float[] vector, int interactionCount) {
        this.vector = vector;
        this.interactionCount = interactionCount;
        this.lastUpdated = Instant.now();
    }
}
