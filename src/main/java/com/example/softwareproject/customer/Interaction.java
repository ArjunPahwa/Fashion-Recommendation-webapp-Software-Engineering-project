package com.example.softwareproject.customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One thing a customer did with a product.
 *
 * The bulk import writes these with a JDBC batch rather than as entities —
 * fifty thousand rows is a batch, not fifty thousand objects — so this entity
 * serves the single-row path that the application itself uses.
 */
@Entity
@Table(name = "interaction")
public class Interaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "product_id", nullable = false)
    private String productId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InteractionKind kind;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    /** Always LIVE: this entity serves the application's own path. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InteractionSource source = InteractionSource.LIVE;

    protected Interaction() {
    }

    Interaction(UUID customerId, String productId, InteractionKind kind) {
        this.customerId = customerId;
        this.productId = productId;
        this.kind = kind;
        this.occurredAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getProductId() {
        return productId;
    }

    public InteractionKind getKind() {
        return kind;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
