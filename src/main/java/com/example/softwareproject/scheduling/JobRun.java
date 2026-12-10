package com.example.softwareproject.scheduling;

import java.time.Instant;
import java.util.UUID;

/**
 * A row of job_run. One row per trigger; retries live on the row, and a
 * re-run is a new row rather than a resurrected one.
 */
public record JobRun(
        UUID id,
        String jobName,
        JobStatus status,
        int attempt,
        TriggerType triggerType,
        String triggeredBy,
        Instant queuedAt,
        Instant startedAt,
        Instant finishedAt,
        Instant heartbeatAt,
        Instant nextAttemptAt,
        String reason,
        String message,
        Integer itemsProcessed) {
}
