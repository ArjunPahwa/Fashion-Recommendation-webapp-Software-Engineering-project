package com.example.softwareproject.scheduling;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Retry and backoff for a failed attempt: scheduler.md section 6.
 */
public record RetryPolicy(int maxAttempts, int backoffSeconds) {

    /**
     * Defect 25: the largest settings allowed, by the author's decision. At
     * both limits the last wait is 3600 x 2^8 s, about 10.7 days, so the
     * shift below cannot overflow. Enforced here, on the request, and by a
     * CHECK in migration V7.
     */
    public static final int MAX_ATTEMPTS = 10;
    public static final int MAX_BACKOFF_SECONDS = 3600;

    public RetryPolicy {
        if (maxAttempts < 1 || maxAttempts > MAX_ATTEMPTS) {
            throw new IllegalArgumentException("maxAttempts must be 1 to " + MAX_ATTEMPTS + ", was " + maxAttempts);
        }
        if (backoffSeconds < 0 || backoffSeconds > MAX_BACKOFF_SECONDS) {
            throw new IllegalArgumentException(
                    "backoffSeconds must be 0 to " + MAX_BACKOFF_SECONDS + ", was " + backoffSeconds);
        }
    }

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
