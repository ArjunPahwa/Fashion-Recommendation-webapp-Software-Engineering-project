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

    JobRun withStatus(JobStatus next) {
        return new JobRun(id, jobName, next, attempt, triggerType, triggeredBy, queuedAt,
                startedAt, finishedAt, heartbeatAt, nextAttemptAt, reason, message, itemsProcessed);
    }

    JobRun started(Instant at) {
        return new JobRun(id, jobName, JobStatus.RUNNING, attempt, triggerType, triggeredBy,
                queuedAt, at, null, at, null, null, message, null);
    }

    JobRun finished(JobStatus next, Instant at, String why) {
        return new JobRun(id, jobName, next, attempt, triggerType, triggeredBy, queuedAt,
                startedAt, at, heartbeatAt, null, why, message, itemsProcessed);
    }

    JobRun succeeded(Instant at, int items) {
        return new JobRun(id, jobName, JobStatus.SUCCEEDED, attempt, triggerType, triggeredBy,
                queuedAt, startedAt, at, heartbeatAt, null, null, message, items);
    }

    JobRun failed(JobStatus next, String why, String failure) {
        String messages = message == null ? failure : message + "\n" + failure;
        return new JobRun(id, jobName, next, attempt, triggerType, triggeredBy, queuedAt,
                startedAt, null, heartbeatAt, null, why, messages, itemsProcessed);
    }

    JobRun retried(Instant at) {
        return new JobRun(id, jobName, JobStatus.PENDING, attempt + 1, triggerType, triggeredBy,
                queuedAt, null, null, null, at, reason, message, null);
    }

    JobRun blocked(JobStatus next, String why) {
        return new JobRun(id, jobName, next, attempt, triggerType, triggeredBy, queuedAt,
                startedAt, finishedAt, heartbeatAt, nextAttemptAt, why, message, itemsProcessed);
    }
}
