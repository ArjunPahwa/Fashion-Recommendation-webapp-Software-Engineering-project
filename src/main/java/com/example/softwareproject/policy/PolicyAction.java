package com.example.softwareproject.policy;

import java.util.List;

/**
 * What a policy does when its conditions match.
 *
 * A sealed interface with one variant per action, rather than one record
 * carrying a nullable value for all of them. The actions genuinely take
 * different things — nothing, a magnitude, a list of sources, an integer cap
 * — and the earlier shape could only hold a number, which is why
 * ENABLE_SOURCE, DISABLE_SOURCE and CAP_PER_CATEGORY were specified in
 * policy-engine.md section 3.4 and left unimplemented.
 *
 * The shape does validation work the validator used to do. "EXCLUDE must not
 * carry a value" is no longer a rule to enforce, because Exclude has no field
 * to put one in. That check survives only in the codec, where JSON can still
 * offer one.
 */
public sealed interface PolicyAction
        permits PolicyAction.Exclude, PolicyAction.Boost, PolicyAction.Penalize,
        PolicyAction.EnableSource, PolicyAction.DisableSource,
        PolicyAction.CapPerCategory {

    Kind kind();

    enum Kind {
        EXCLUDE, BOOST, PENALIZE, ENABLE_SOURCE, DISABLE_SOURCE, CAP_PER_CATEGORY
    }

    /** Removes a candidate outright. Hard, and never overridden by an adjustment. */
    record Exclude() implements PolicyAction {
        @Override
        public Kind kind() {
            return Kind.EXCLUDE;
        }
    }

    /** Adds to a candidate's score. */
    record Boost(double magnitude) implements PolicyAction {
        @Override
        public Kind kind() {
            return Kind.BOOST;
        }
    }

    /**
     * Subtracts from a candidate's score.
     *
     * Carries a positive magnitude. A negative Boost would express the same
     * thing a second way, and two ways to say one thing invites policies that
     * disagree with each other for no reason.
     */
    record Penalize(double magnitude) implements PolicyAction {
        @Override
        public Kind kind() {
            return Kind.PENALIZE;
        }
    }

    /** Adds sources to the set the orchestrator will invoke. */
    record EnableSource(List<Candidate.Source> sources) implements PolicyAction {

        public EnableSource {
            sources = List.copyOf(sources);
        }

        @Override
        public Kind kind() {
            return Kind.ENABLE_SOURCE;
        }
    }

    /**
     * Removes sources from the set the orchestrator will invoke.
     *
     * This is how cold start is expressed: a policy matching
     * user.interaction_count EQ 0 disables the sources that need history.
     * The orchestrator has no branch for a new customer — it has a smaller
     * source set, resolved by configuration.
     */
    record DisableSource(List<Candidate.Source> sources) implements PolicyAction {

        public DisableSource {
            sources = List.copyOf(sources);
        }

        @Override
        public Kind kind() {
            return Kind.DISABLE_SOURCE;
        }
    }

    /** Limits how many products of one category may appear in the final list. */
    record CapPerCategory(int limit) implements PolicyAction {
        @Override
        public Kind kind() {
            return Kind.CAP_PER_CATEGORY;
        }
    }

    // ------------------------------------------------------------- factories

    static PolicyAction exclude() {
        return new Exclude();
    }

    static PolicyAction boost(double magnitude) {
        return new Boost(magnitude);
    }

    static PolicyAction penalize(double magnitude) {
        return new Penalize(magnitude);
    }

    static PolicyAction enableSource(List<Candidate.Source> sources) {
        return new EnableSource(sources);
    }

    static PolicyAction disableSource(List<Candidate.Source> sources) {
        return new DisableSource(sources);
    }

    static PolicyAction capPerCategory(int limit) {
        return new CapPerCategory(limit);
    }

    /** The adjustment this action contributes: positive to boost, negative to penalise. */
    default double signedValue() {
        return switch (this) {
            case Boost boost -> boost.magnitude();
            case Penalize penalize -> -penalize.magnitude();
            default -> 0.0;
        };
    }
}
