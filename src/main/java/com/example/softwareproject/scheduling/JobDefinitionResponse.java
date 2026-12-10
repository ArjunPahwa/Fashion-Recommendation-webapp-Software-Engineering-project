package com.example.softwareproject.scheduling;

import java.time.Instant;

/** A job definition as the API publishes it. */
public record JobDefinitionResponse(
        String name,
        String cronExpression,
        boolean enabled,
        String dependsOn,
        int maxAttempts,
        int backoffSeconds,
        int maxDurationMs,
        Instant lastSucceededAt,
        int version) {

    static JobDefinitionResponse from(JobDefinition definition) {
        return new JobDefinitionResponse(
                definition.name(), definition.cronExpression(), definition.enabled(),
                definition.dependsOn(), definition.maxAttempts(), definition.backoffSeconds(),
                definition.maxDurationMs(), definition.lastSucceededAt(), definition.version());
    }
}
