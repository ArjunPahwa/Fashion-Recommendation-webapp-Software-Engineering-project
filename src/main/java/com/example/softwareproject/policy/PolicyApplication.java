package com.example.softwareproject.policy;

/**
 * A record that one policy affected one candidate.
 *
 * No policy may change the output without producing one of these. A silent
 * policy effect is a defect, not an optimisation.
 */
public record PolicyApplication(
        String productId,
        String policyId,
        Effect effect,
        Double value) {

    public enum Effect {
        EXCLUDED, BOOSTED, PENALIZED, SOURCE_ENABLED, SOURCE_DISABLED, CAPPED, OVERRIDDEN
    }

    public static PolicyApplication excluded(String productId, String policyId) {
        return new PolicyApplication(productId, policyId, Effect.EXCLUDED, null);
    }

    public static PolicyApplication adjusted(String productId, String policyId, double signedValue) {
        Effect effect = signedValue >= 0 ? Effect.BOOSTED : Effect.PENALIZED;
        return new PolicyApplication(productId, policyId, effect, signedValue);
    }
}
