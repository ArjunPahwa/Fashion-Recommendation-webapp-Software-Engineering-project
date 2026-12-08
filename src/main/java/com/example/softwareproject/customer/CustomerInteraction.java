package com.example.softwareproject.customer;

import java.time.Instant;

/**
 * One thing a customer did, as the profile calculation needs it.
 *
 * Deliberately not the JPA entity: the calculator is plain arithmetic and is
 * tested without a database, so it takes the three fields it actually uses
 * rather than a persistent object with a customer, an id and a lifecycle.
 */
public record CustomerInteraction(String productId, InteractionKind kind, Instant occurredAt) {
}
