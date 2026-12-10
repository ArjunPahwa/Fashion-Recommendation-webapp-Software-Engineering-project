package com.example.softwareproject.scheduling;

import java.time.Instant;

/**
 * Whether a job's dependency is satisfied: scheduler.md section 4.1.
 */
public final class DependencyRule {

    private DependencyRule() {
    }

    public static boolean isSatisfied(Instant dependencyLastSucceededAt, Instant ownLastSucceededAt) {
        throw new UnsupportedOperationException("not implemented");
    }
}
