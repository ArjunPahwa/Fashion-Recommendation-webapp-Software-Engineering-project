package com.example.softwareproject.scheduling;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Retry and backoff for a failed attempt: scheduler.md section 6.
 */
public record RetryPolicy(int maxAttempts, int backoffSeconds) {

    /** The wait after the given attempt fails. */
    public Duration backoffAfter(int failedAttempt) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** When the next attempt may start, or empty if attempts are exhausted. */
    public Optional<Instant> nextAttemptAt(int failedAttempt, Instant failedAt) {
        throw new UnsupportedOperationException("not implemented");
    }
}
