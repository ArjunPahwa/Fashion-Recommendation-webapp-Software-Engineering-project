package com.example.softwareproject.scheduling;

import java.time.Duration;

/** Timing values from scheduler.md section 11.5. */
public record SchedulerSettings(
        Duration heartbeatInterval,
        Duration staleAfter,
        Duration blockedWarningAfter) {

    public static SchedulerSettings defaults() {
        return new SchedulerSettings(
                Duration.ofSeconds(10), Duration.ofSeconds(60), Duration.ofHours(24));
    }
}
