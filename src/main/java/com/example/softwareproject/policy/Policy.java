package com.example.softwareproject.policy;

import java.util.Comparator;

/**
 * A stored, administrator-editable rule.
 *
 * Deliberately a plain record with no Spring annotations: the engine must be
 * unit-testable without an application context, per CLAUDE.md section 2.
 */
public record Policy(
        String id,
        String name,
        Scope scope,
        Type type,
        int priority,
        boolean enabled,
        ConditionGroup when,
        PolicyAction then) {

    /**
     * The order policies are evaluated in, everywhere.
     *
     * Floating-point addition is not associative, so summing the same
     * adjustments in a different sequence can change the last bit of a score
     * and with it the ranking of near-ties. A fixed total order is what makes
     * the output reproducible.
     *
     * Defined here rather than in each evaluator because it was already
     * written out twice, and a determinism rule with two copies is a
     * determinism rule waiting to have one of them edited.
     */
    public static final Comparator<Policy> EVALUATION_ORDER =
            Comparator.comparingInt(Policy::priority).thenComparing(Policy::id);

    public enum Scope {
        /** Evaluated once per request, before any candidate source is called. */
        PRE_RETRIEVAL,
        /** Evaluated once per candidate, after retrieval. */
        CANDIDATE,
        /** Evaluated once over the ranked list. */
        POST_RANKING
    }

    public enum Type {
        /** Excludes a candidate outright. Always beats SOFT. */
        HARD,
        /** Adjusts a candidate's score. */
        SOFT
    }
}
