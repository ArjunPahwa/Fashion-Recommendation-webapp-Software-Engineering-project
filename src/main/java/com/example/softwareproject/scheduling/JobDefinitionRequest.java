package com.example.softwareproject.scheduling;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * An edit to a job definition. The whole definition is sent, with the
 * version it was read at.
 *
 * cronExpression and dependsOn are nullable on purpose: no schedule and no
 * dependency are both meaningful values.
 */
public record JobDefinitionRequest(
        String cronExpression,
        @NotNull Boolean enabled,
        String dependsOn,
        @NotNull @Min(1) Integer maxAttempts,
        @NotNull @Min(0) Integer backoffSeconds,
        @NotNull @Min(1) Integer maxDurationMs,
        @NotNull Integer version) {
}
