package com.example.softwareproject.scheduling;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Retry and backoff for a failed attempt: scheduler.md section 6.
 */
public record RetryPolicy(int maxAttempts, int backoffSeconds) {

    /** Defect 25: the largest settings allowed. Not yet enforced. */
    public static final int MAX_ATTEMPTS = 10;
    public static final int MAX_BACKOFF_SECONDS = 3600;

    /** The wait after the given attempt fails. */
    public Duration backoffAfter(int failedAttempt) {
        return Duration.ofSeconds((long) backoffSeconds << (failedAttempt - 1));
    }

    /** When the next attempt may start, or empty if attempts are exhausted. */
    public Optional<Instant> nextAttemptAt(int failedAttempt, Instant failedAt) {
        if (failedAttempt >= maxAttempts) {
            return Optional.empty();
        }
        return Optional.of(failedAt.plus(backoffAfter(failedAttempt)));
    }
}
