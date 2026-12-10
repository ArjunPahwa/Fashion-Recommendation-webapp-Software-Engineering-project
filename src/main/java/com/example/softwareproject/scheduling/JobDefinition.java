package com.example.softwareproject.scheduling;

import java.time.Instant;

/** A row of job_definition: configuration, not code. */
public record JobDefinition(
        String name,
        String cronExpression,
        boolean enabled,
        String dependsOn,
        int maxAttempts,
        int backoffSeconds,
        int maxDurationMs,
        Instant lastSucceededAt,
        int version) {

    public RetryPolicy retryPolicy() {
        return new RetryPolicy(maxAttempts, backoffSeconds);
    }
}
