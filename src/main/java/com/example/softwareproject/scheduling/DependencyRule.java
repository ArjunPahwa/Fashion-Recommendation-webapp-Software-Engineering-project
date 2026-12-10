package com.example.softwareproject.scheduling;

import java.time.Instant;

/**
 * Whether a job's dependency is satisfied: scheduler.md section 4.1.
 */
public final class DependencyRule {

    private DependencyRule() {
    }

    /**
     * Satisfied when the dependency has succeeded since this job last did.
     * Strictly after: a tie is not evidence of new input.
     */
    public static boolean isSatisfied(Instant dependencyLastSucceededAt, Instant ownLastSucceededAt) {
        if (dependencyLastSucceededAt == null) {
            return false;
        }
        return ownLastSucceededAt == null || dependencyLastSucceededAt.isAfter(ownLastSucceededAt);
    }
}
