package com.example.softwareproject.scheduling;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.SimpleTriggerContext;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Section 7 of docs/design/scheduler.md: the schedule is data, so changing a
 * cron expression must take effect without a restart.
 *
 * Uses a real ThreadPoolTaskScheduler and no application context. The cron
 * expressions fire on the first of January, so nothing fires during the test;
 * what is checked is what is registered.
 */
class JobTimersTest {

    private static final String NEW_YEAR = "0 0 0 1 1 *";
    private static final String NEW_YEAR_NOON = "0 0 12 1 1 *";

    private ThreadPoolTaskScheduler taskScheduler;
    private JobTimers timers;

    @BeforeEach
    void start() {
        taskScheduler = new ThreadPoolTaskScheduler();
        taskScheduler.initialize();
        timers = new JobTimers(taskScheduler, new JobScheduler(
                null, List.of(), Clock.systemUTC(), SchedulerSettings.defaults(), (run, from, to) -> { }));
    }

    @AfterEach
    void stop() {
        taskScheduler.shutdown();
    }

    @Test
    @DisplayName("An enabled job with a cron expression is registered")
    void enabledJobIsRegistered() {
        timers.register(definition(NEW_YEAR, true));

        assertEquals(Map.of("TEST_A", NEW_YEAR), timers.registered());
        assertEquals(1, queued());
    }

    @Test
    @DisplayName("A changed cron expression replaces the old registration without a restart")
    void changedCronIsReRegistered() {
        timers.register(definition(NEW_YEAR, true));
        timers.register(definition(NEW_YEAR_NOON, true));

        assertEquals(Map.of("TEST_A", NEW_YEAR_NOON), timers.registered());
        assertEquals(1, queued(), "the old timer is cancelled, not left firing beside the new one");
    }

    @Test
    @DisplayName("Disabling a job or clearing its cron removes its timer")
    void disabledOrUnscheduledIsUnregistered() {
        timers.register(definition(NEW_YEAR, true));
        timers.register(definition(NEW_YEAR, false));
        assertEquals(Map.of(), timers.registered());

        timers.register(definition(NEW_YEAR, true));
        timers.register(definition(null, true));
        assertEquals(Map.of(), timers.registered());
        assertEquals(0, queued());
    }

    @Test
    @DisplayName("Cron expressions are read in UTC, whatever the host's time zone")
    void cronIsReadInUtc() {
        // The scheduler's clock is UTC. A CronTrigger built without a zone
        // reads its expression in the zone of the task scheduler's clock,
        // which is the host's: "0 0 3 * * *" meant 03:00 CET on a laptop and
        // 03:00 UTC in a container. The host clock here is deliberately not
        // UTC.
        Instant noon = Instant.parse("2026-12-10T12:00:00Z");
        Clock hostInIndia = Clock.fixed(noon, ZoneId.of("Asia/Kolkata"));

        Instant next = JobTimers.trigger("0 0 3 * * *").nextExecution(new SimpleTriggerContext(hostInIndia));

        assertEquals(Instant.parse("2026-12-11T03:00:00Z"), next);
    }

    @Test
    @DisplayName("Timers switched off register nothing, whatever the definition says (defect 34)")
    void disabledTimersRegisterNothing() {
        JobTimers off = new JobTimers(taskScheduler, new JobScheduler(
                null, List.of(), Clock.systemUTC(), SchedulerSettings.defaults(), (run, from, to) -> { }), false);

        off.register(definition(NEW_YEAR, true));

        assertEquals(Map.of(), off.registered());
        assertEquals(0, queued());
    }

    private int queued() {
        ThreadPoolTaskScheduler scheduler = taskScheduler;
        scheduler.getScheduledThreadPoolExecutor().purge();
        return scheduler.getScheduledThreadPoolExecutor().getQueue().size();
    }

    private static JobDefinition definition(String cron, boolean enabled) {
        return new JobDefinition("TEST_A", cron, enabled, null, 3, 60, 60_000, null, 0);
    }
}
