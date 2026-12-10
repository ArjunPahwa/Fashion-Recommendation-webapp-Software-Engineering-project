package com.example.softwareproject.scheduling;

import java.time.Instant;
import java.util.UUID;

/** A job run as the API publishes it. */
public record JobRunResponse(
        UUID id,
        String jobName,
        JobStatus status,
        int attempt,
        TriggerType triggerType,
        String triggeredBy,
        Instant queuedAt,
        Instant startedAt,
        Instant finishedAt,
        Instant nextAttemptAt,
        String reason,
        String message,
        Integer itemsProcessed) {

    static JobRunResponse from(JobRun run) {
        return new JobRunResponse(
                run.id(), run.jobName(), run.status(), run.attempt(), run.triggerType(),
                run.triggeredBy(), run.queuedAt(), run.startedAt(), run.finishedAt(),
                run.nextAttemptAt(), run.reason(), run.message(), run.itemsProcessed());
    }
}
