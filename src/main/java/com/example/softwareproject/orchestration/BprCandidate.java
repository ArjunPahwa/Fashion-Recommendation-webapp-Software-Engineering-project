package com.example.softwareproject.orchestration;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * One precomputed BPR candidate.
 *
 * Keyed by customer and product together: a product appears at most once in a
 * customer's list, and the rank carries the ordering. Migration V4 also makes
 * (customer, rank) unique, so a half-finished import cannot leave an ordering
 * that is not an ordering.
 */
@Entity
@Table(name = "bpr_candidate")
@IdClass(BprCandidate.Key.class)
public class BprCandidate {

    @Id
    @Column(name = "customer_id")
    private UUID customerId;

    @Id
    @Column(name = "product_id")
    private String productId;

    @Column(name = "source_rank", nullable = false)
    private int sourceRank;

    @Column(nullable = false)
    private double score;

    protected BprCandidate() {
    }

    BprCandidate(UUID customerId, String productId, int sourceRank, double score) {
        this.customerId = customerId;
        this.productId = productId;
        this.sourceRank = sourceRank;
        this.score = score;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getProductId() {
        return productId;
    }

    public int getSourceRank() {
        return sourceRank;
    }

    public double getScore() {
        return score;
    }

    /** The composite key. */
    public static class Key implements Serializable {

        private UUID customerId;
        private String productId;

        public Key() {
        }

        public Key(UUID customerId, String productId) {
            this.customerId = customerId;
            this.productId = productId;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Key key)) {
                return false;
            }
            return Objects.equals(customerId, key.customerId)
                    && Objects.equals(productId, key.productId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(customerId, productId);
        }
    }
}
