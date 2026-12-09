package com.example.softwareproject.customer;

import java.util.Map;

/**
 * The parameters of the profile calculation, from proposal section 5.4:
 * "incremental preference-profile updates using interaction weights and time
 * decay".
 *
 * A purchase is the strongest statement of preference available. A wishlist
 * addition is deliberate and durable but not acted on. A like is deliberate
 * and momentary. A view may be accidental, so it counts for little.
 *
 * The half-life is 90 days, roughly a fashion season, which fits the domain
 * and lines up with the context.season policy field.
 *
 * Held as a value rather than as constants so the numbers appear in one place
 * and a test can vary them.
 */
public record ProfileWeights(Map<InteractionKind, Double> kindWeights, int halfLifeDays) {

    public static ProfileWeights defaults() {
        return new ProfileWeights(Map.of(
                InteractionKind.PURCHASE, 1.0,
                InteractionKind.WISHLIST, 0.6,
                InteractionKind.LIKE, 0.4,
                InteractionKind.VIEW, 0.1), 90);
    }

    public double weightFor(InteractionKind kind) {
        Double weight = kindWeights.get(kind);
        if (weight == null) {
            throw new IllegalStateException("No weight configured for " + kind);
        }
        return weight;
    }
}
