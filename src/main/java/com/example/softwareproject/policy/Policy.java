package com.example.softwareproject.policy;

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
