package com.example.softwareproject.scheduling;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Section 6 of docs/design/scheduler.md: three attempts, backoff doubling from
 * sixty seconds.
 */
class RetryPolicyTest {

    private static final Instant FAILED_AT = Instant.parse("2026-12-10T12:00:00Z");
    private static final RetryPolicy DEFAULT = new RetryPolicy(3, 60);

    @Test
    @DisplayName("A first failure with three attempts allowed is retried after sixty seconds")
    void firstFailureIsRetried() {
        assertEquals(Optional.of(FAILED_AT.plusSeconds(60)), DEFAULT.nextAttemptAt(1, FAILED_AT));
    }

    @Test
    @DisplayName("A third failure with three attempts allowed is final")
    void thirdFailureIsFinal() {
        assertEquals(Optional.empty(), DEFAULT.nextAttemptAt(3, FAILED_AT));
    }

    @Test
    @DisplayName("Backoff doubles: 60 s, 120 s, 240 s")
    void backoffDoubles() {
        assertEquals(Duration.ofSeconds(60), DEFAULT.backoffAfter(1));
        assertEquals(Duration.ofSeconds(120), DEFAULT.backoffAfter(2));
        assertEquals(Duration.ofSeconds(240), DEFAULT.backoffAfter(3));
    }

    @Test
    @DisplayName("At the largest settings the last wait is still positive (defect 25)")
    void largestSettingsDoNotOverflow() {
        RetryPolicy largest = new RetryPolicy(RetryPolicy.MAX_ATTEMPTS, RetryPolicy.MAX_BACKOFF_SECONDS);

        assertEquals(10, RetryPolicy.MAX_ATTEMPTS);
        assertEquals(3600, RetryPolicy.MAX_BACKOFF_SECONDS);
        assertEquals(Duration.ofSeconds(3600L * 256), largest.backoffAfter(RetryPolicy.MAX_ATTEMPTS - 1));
    }

    @Test
    @DisplayName("Settings past the limits are refused, not computed (defect 25)")
    void settingsPastTheLimitsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(11, 60));
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(3, 3601));
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(0, 60));
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(3, -1));
    }

    @Test
    @DisplayName("One attempt allowed means no retry at all")
    void singleAttemptIsFinal() {
        assertEquals(Optional.empty(), new RetryPolicy(1, 60).nextAttemptAt(1, FAILED_AT));
    }
}
