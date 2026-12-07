package com.example.softwareproject.policy;

/**
 * What a policy does when its conditions match.
 *
 * PENALIZE carries a positive magnitude and is subtracted. A negative BOOST is
 * rejected by validation: two ways to express one thing invites inconsistency.
 */
public record PolicyAction(Kind kind, Double value) {

    public enum Kind {
        EXCLUDE, BOOST, PENALIZE, ENABLE_SOURCE, DISABLE_SOURCE, CAP_PER_CATEGORY
    }

    public static PolicyAction exclude() {
        return new PolicyAction(Kind.EXCLUDE, null);
    }

    public static PolicyAction boost(double magnitude) {
        return new PolicyAction(Kind.BOOST, magnitude);
    }

    public static PolicyAction penalize(double magnitude) {
        return new PolicyAction(Kind.PENALIZE, magnitude);
    }

    /** The adjustment this action contributes: positive for a boost, negative for a penalty. */
    public double signedValue() {
        return switch (kind) {
            case BOOST -> value;
            case PENALIZE -> -value;
            default -> 0.0;
        };
    }
}
