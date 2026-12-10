package com.example.softwareproject.scheduling;

import com.example.softwareproject.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.example.softwareproject.scheduling.JobStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The cases in section 9 of docs/design/scheduler.md that need the database:
 * duplicate prevention lives in a partial unique index, and dependencies,
 * retries and crash recovery are all decided from rows.
 *
 * Each test builds its own scheduler over the real JobStore, with test jobs
 * and a clock it moves by hand. The test jobs have definitions of their own
 * (TEST_*), so nothing here depends on the three real jobs or on the
 * catalogue fixtures. Ticks are called directly: the application's own timer
 * is switched off in test configuration, so nothing runs that a test did not
 * ask for.
 */
class JobSchedulerTest extends AbstractIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-12-10T12:00:00Z");

    @Autowired
    private JobStore store;

    @Autowired
    private JdbcTemplate jdbc;

    private MutableClock clock;
    private final List<Transition> transitions = Collections.synchronizedList(new ArrayList<>());

    record Transition(UUID runId, JobStatus from, JobStatus to, JobRun run) {
    }

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM job_run");
        jdbc.update("UPDATE job_definition SET depends_on = NULL WHERE name LIKE 'TEST_%'");
        jdbc.update("DELETE FROM job_definition WHERE name LIKE 'TEST_%'");
        clock = new MutableClock(T0);
        transitions.clear();
    }

    // -------------------------------------------------------------- duplicates

    @Test
    @DisplayName("Two concurrent triggers produce one run and one SKIPPED")
    void concurrentTriggers() throws Exception {
        define("TEST_A", null, 3);
        JobScheduler scheduler = scheduler(succeeding("TEST_A"));

        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<JobRun>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
                }));
            }
            List<JobStatus> statuses = new ArrayList<>();
            for (Future<JobRun> result : results) {
                statuses.add(result.get(10, TimeUnit.SECONDS).status());
            }
            assertTrue(statuses.containsAll(List.of(PENDING, SKIPPED)), statuses.toString());
        } finally {
            pool.shutdownNow();
        }

        List<JobRun> runs = store.runs("TEST_A");
        assertEquals(2, runs.size());
        JobRun skipped = runs.stream().filter(run -> run.status() == SKIPPED).findFirst().orElseThrow();
        assertEquals("ALREADY_ACTIVE", skipped.reason());
    }

    @Test
    @DisplayName("A trigger while a run is BLOCKED is SKIPPED")
    void triggerWhileBlocked() {
        define("TEST_DEP", null, 3);
        define("TEST_B", "TEST_DEP", 3);
        JobScheduler scheduler = scheduler(succeeding("TEST_B"), succeeding("TEST_DEP"));

        scheduler.trigger("TEST_B", TriggerType.MANUAL, null);
        scheduler.tick();
        assertEquals(BLOCKED, only("TEST_B").status());

        JobRun second = scheduler.trigger("TEST_B", TriggerType.MANUAL, null);

        assertEquals(SKIPPED, second.status());
        assertEquals("ALREADY_ACTIVE", second.reason());
    }

    @Test
    @DisplayName("A trigger after the previous run finished creates a new run")
    void triggerAfterTerminal() {
        define("TEST_A", null, 3);
        JobScheduler scheduler = scheduler(succeeding("TEST_A"));

        JobRun first = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        scheduler.tick();
        JobRun second = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);

        assertEquals(PENDING, second.status());
        assertNotEquals(first.id(), second.id());
        assertEquals(SUCCEEDED, store.run(first.id()).orElseThrow().status());
    }

    @Test
    @DisplayName("Triggering an unknown job is refused rather than recorded")
    void unknownJob() {
        JobScheduler scheduler = scheduler();
        assertThrows(JobNotFoundException.class,
                () -> scheduler.trigger("TEST_NOWHERE", TriggerType.MANUAL, null));
    }

    // ------------------------------------------------------------ dependencies

    @Test
    @DisplayName("A job whose dependency never succeeded is BLOCKED")
    void dependencyNeverSucceeded() {
        define("TEST_DEP", null, 3);
        define("TEST_B", "TEST_DEP", 3);
        JobScheduler scheduler = scheduler(succeeding("TEST_B"), succeeding("TEST_DEP"));

        scheduler.trigger("TEST_B", TriggerType.MANUAL, null);
        scheduler.tick();

        JobRun run = only("TEST_B");
        assertEquals(BLOCKED, run.status());
        assertEquals("WAITING_FOR_DEPENDENCY", run.reason());
    }

    @Test
    @DisplayName("A dependency that succeeded before this job's last success blocks it")
    void dependencyOlderThanOwnSuccess() {
        define("TEST_DEP", null, 3);
        define("TEST_B", "TEST_DEP", 3);
        lastSucceeded("TEST_DEP", T0.minus(2, ChronoUnit.DAYS));
        lastSucceeded("TEST_B", T0.minus(1, ChronoUnit.DAYS));
        JobScheduler scheduler = scheduler(succeeding("TEST_B"), succeeding("TEST_DEP"));

        scheduler.trigger("TEST_B", TriggerType.MANUAL, null);
        scheduler.tick();

        assertEquals(BLOCKED, only("TEST_B").status());
    }

    @Test
    @DisplayName("A dependency that succeeded after this job's last success lets it run")
    void dependencyNewerThanOwnSuccess() {
        define("TEST_DEP", null, 3);
        define("TEST_B", "TEST_DEP", 3);
        lastSucceeded("TEST_DEP", T0.minus(1, ChronoUnit.DAYS));
        lastSucceeded("TEST_B", T0.minus(2, ChronoUnit.DAYS));
        JobScheduler scheduler = scheduler(succeeding("TEST_B"), succeeding("TEST_DEP"));

        scheduler.trigger("TEST_B", TriggerType.MANUAL, null);
        scheduler.tick();

        assertEquals(SUCCEEDED, only("TEST_B").status());
        assertEquals(T0, definition("TEST_B").lastSucceededAt(),
                "a success moves the job's own mark, which is what the next run is compared with");
    }

    @Test
    @DisplayName("A job that never succeeded runs once its dependency has succeeded once")
    void neverSucceededAndDependencyDidOnce() {
        define("TEST_DEP", null, 3);
        define("TEST_B", "TEST_DEP", 3);
        lastSucceeded("TEST_DEP", T0.minus(1, ChronoUnit.DAYS));
        JobScheduler scheduler = scheduler(succeeding("TEST_B"), succeeding("TEST_DEP"));

        scheduler.trigger("TEST_B", TriggerType.MANUAL, null);
        scheduler.tick();

        assertEquals(SUCCEEDED, only("TEST_B").status());
    }

    @Test
    @DisplayName("A dependency that is RUNNING blocks, and the job runs on the tick after it succeeds")
    void dependencyRunning() {
        define("TEST_DEP", null, 3);
        define("TEST_B", "TEST_DEP", 3);
        insertRun("TEST_DEP", RUNNING, T0);
        JobScheduler scheduler = scheduler(succeeding("TEST_B"), succeeding("TEST_DEP"));

        scheduler.trigger("TEST_B", TriggerType.MANUAL, null);
        scheduler.tick();
        assertEquals(BLOCKED, only("TEST_B").status());

        // The dependency finishes elsewhere; the blocked run notices on the
        // next tick rather than waiting for anyone to re-trigger it.
        jdbc.update("UPDATE job_run SET status = 'SUCCEEDED' WHERE job_name = 'TEST_DEP'");
        lastSucceeded("TEST_DEP", T0);
        clock.advance(Duration.ofSeconds(5));
        scheduler.tick();

        assertEquals(SUCCEEDED, only("TEST_B").status());
        assertTrue(sequence(only("TEST_B").id()).containsAll(List.of(
                        step(PENDING, BLOCKED), step(BLOCKED, PENDING), step(PENDING, RUNNING))),
                sequence(only("TEST_B").id()).toString());
    }

    @Test
    @DisplayName("A dependency that reached FAILED_TERMINAL leaves the job BLOCKED, and says so")
    void dependencyFailedTerminal() {
        define("TEST_DEP", null, 3);
        define("TEST_B", "TEST_DEP", 3);
        insertRun("TEST_DEP", FAILED_TERMINAL, T0);
        JobScheduler scheduler = scheduler(succeeding("TEST_B"), succeeding("TEST_DEP"));

        scheduler.trigger("TEST_B", TriggerType.MANUAL, null);
        scheduler.tick();
        scheduler.tick();

        JobRun run = only("TEST_B");
        assertEquals(BLOCKED, run.status());
        // The warning is on the row, not only in a log: a run that will never
        // start has to be visible where an administrator looks at runs.
        assertEquals("DEPENDENCY_FAILED", run.reason());
    }

    // ------------------------------------------------------------------ retry

    @Test
    @DisplayName("A first failed attempt goes FAILED then PENDING, as attempt 2, after sixty seconds")
    void firstFailureIsRetried() {
        define("TEST_A", null, 3);
        JobScheduler scheduler = scheduler(failing("TEST_A", new AtomicInteger()));

        JobRun run = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        scheduler.tick();

        JobRun after = store.run(run.id()).orElseThrow();
        assertEquals(PENDING, after.status());
        assertEquals(2, after.attempt());
        assertEquals(T0.plusSeconds(60), after.nextAttemptAt());
        assertTrue(after.message().contains("boom"), "the failure message is kept: " + after.message());
        assertTrue(sequence(run.id()).containsAll(List.of(step(RUNNING, FAILED), step(FAILED, PENDING))),
                sequence(run.id()).toString());
    }

    @Test
    @DisplayName("A retry waits out its backoff")
    void retryWaitsForBackoff() {
        define("TEST_A", null, 3);
        AtomicInteger calls = new AtomicInteger();
        JobScheduler scheduler = scheduler(failing("TEST_A", calls));

        scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        scheduler.tick();
        clock.advance(Duration.ofSeconds(59));
        scheduler.tick();

        assertEquals(1, calls.get(), "attempt 2 must not start before its backoff has passed");
    }

    @Test
    @DisplayName("The third failure with three attempts is FAILED_TERMINAL, after backoffs of 60 s and 120 s")
    void thirdFailureIsTerminal() {
        define("TEST_A", null, 3);
        AtomicInteger calls = new AtomicInteger();
        JobScheduler scheduler = scheduler(failing("TEST_A", calls));

        JobRun run = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        scheduler.tick();
        assertEquals(T0.plusSeconds(60), store.run(run.id()).orElseThrow().nextAttemptAt());

        clock.advance(Duration.ofSeconds(60));
        scheduler.tick();
        assertEquals(T0.plusSeconds(60 + 120), store.run(run.id()).orElseThrow().nextAttemptAt());

        clock.advance(Duration.ofSeconds(120));
        scheduler.tick();

        JobRun after = store.run(run.id()).orElseThrow();
        assertEquals(FAILED_TERMINAL, after.status());
        assertEquals(3, after.attempt());
        assertEquals(3, calls.get());
        assertNotNull(after.finishedAt());
    }

    @Test
    @DisplayName("Backoff across three retries is 60 s, 120 s and 240 s")
    void backoffAcrossThreeRetries() {
        define("TEST_A", null, 4);
        JobScheduler scheduler = scheduler(failing("TEST_A", new AtomicInteger()));

        JobRun run = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        List<Long> waits = new ArrayList<>();
        for (int attempt = 1; attempt <= 3; attempt++) {
            Instant failedAt = clock.instant();
            scheduler.tick();
            Instant next = store.run(run.id()).orElseThrow().nextAttemptAt();
            waits.add(Duration.between(failedAt, next).toSeconds());
            clock.advance(Duration.between(failedAt, next));
        }

        assertEquals(List.of(60L, 120L, 240L), waits);
    }

    @Test
    @DisplayName("A job that succeeds on attempt 2 is SUCCEEDED with attempt 2 recorded")
    void succeedsOnSecondAttempt() {
        define("TEST_A", null, 3);
        AtomicInteger calls = new AtomicInteger();
        Job flaky = job("TEST_A", () -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("first time fails");
            }
            return 7;
        });
        JobScheduler scheduler = scheduler(flaky);

        JobRun run = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        scheduler.tick();
        clock.advance(Duration.ofSeconds(60));
        scheduler.tick();

        JobRun after = store.run(run.id()).orElseThrow();
        assertEquals(SUCCEEDED, after.status());
        assertEquals(2, after.attempt());
        assertEquals(7, after.itemsProcessed());
    }

    // ---------------------------------------------------------------- timeout

    @Test
    @DisplayName("A run over max_duration_ms is TIMED_OUT and counts as a failed attempt")
    void timeoutIsAFailedAttempt() {
        define("TEST_A", null, 2, 200);
        Job slow = job("TEST_A", () -> {
            Thread.sleep(10_000);
            return 0;
        });
        JobScheduler scheduler = scheduler(slow);

        JobRun run = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        long started = System.nanoTime();
        scheduler.tick();
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        assertTrue(elapsedMs < 5_000, "the tick must stop waiting at the limit, took " + elapsedMs + " ms");
        JobRun after = store.run(run.id()).orElseThrow();
        assertEquals(PENDING, after.status());
        assertEquals(2, after.attempt());
        assertEquals("TIMED_OUT", after.reason());
        assertTrue(sequence(run.id()).containsAll(List.of(step(RUNNING, TIMED_OUT), step(TIMED_OUT, PENDING))),
                sequence(run.id()).toString());
    }

    @Test
    @DisplayName("A timed-out attempt that ignores interruption is not overlapped by its retry (defect 19)")
    void timedOutAttemptIsNotOverlapped() throws Exception {
        // A job need not respond to interruption. Reconciliation and the
        // importer's profile phase now stop between customers when
        // interrupted, but nothing requires a job to, and the importer's
        // history phase is one transaction that runs to the end. This job
        // busy-waits until released, so cancelling it does not stop it.
        define("TEST_A", null, 3, 200);
        AtomicBoolean release = new AtomicBoolean(false);
        AtomicInteger running = new AtomicInteger();
        AtomicInteger mostAtOnce = new AtomicInteger();
        AtomicInteger starts = new AtomicInteger();
        Job stubborn = job("TEST_A", () -> {
            starts.incrementAndGet();
            mostAtOnce.accumulateAndGet(running.incrementAndGet(), Math::max);
            try {
                while (!release.get()) {
                    Thread.onSpinWait();
                }
                return 1;
            } finally {
                running.decrementAndGet();
            }
        });
        JobScheduler scheduler = scheduler(stubborn);
        try {
            overlapScenario(scheduler, release, running, mostAtOnce, starts);
        } finally {
            // A failure must not leave spinning workers behind for the rest
            // of the suite.
            release.set(true);
        }
    }

    private void overlapScenario(JobScheduler scheduler, AtomicBoolean release, AtomicInteger running,
                                 AtomicInteger mostAtOnce, AtomicInteger starts) throws Exception {
        JobRun run = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        scheduler.tick();
        assertEquals(PENDING, store.run(run.id()).orElseThrow().status());
        assertEquals(1, running.get(), "the timed-out attempt is still working");

        clock.advance(Duration.ofSeconds(61));
        scheduler.tick();

        assertEquals(1, starts.get(), "the retry must not start while the first attempt still runs");
        assertEquals(PENDING, store.run(run.id()).orElseThrow().status());

        release.set(true);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (running.get() > 0 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        scheduler.tick();

        assertEquals(2, starts.get(), "once the first attempt has finished, the retry runs");
        assertEquals(1, mostAtOnce.get(), "never two attempts at once");
        assertEquals(SUCCEEDED, store.run(run.id()).orElseThrow().status());
    }

    @Test
    @DisplayName("A trigger during a failed attempt's retry is SKIPPED, and the retry is not stranded (defect 20)")
    void triggerDuringFailureIsSkipped() throws Exception {
        // The failure path goes RUNNING -> FAILED -> PENDING. FAILED is not
        // covered by the one-active-run index, so a trigger that lands between
        // the two moves must not be able to slip a second run in. The listener
        // triggers from another thread as a timer or an administrator would.
        // Before the fix it fired as the run reached FAILED, between the two
        // moves; since the fix it fires after both have committed, so the
        // trigger now meets the PENDING retry. The test still fails on the old
        // code, where the trigger slipped in and stranded the run in FAILED.
        define("TEST_A", null, 3);
        AtomicInteger calls = new AtomicInteger();
        List<JobRun> concurrent = Collections.synchronizedList(new ArrayList<>());
        ExecutorService other = Executors.newSingleThreadExecutor();
        JobScheduler[] holder = new JobScheduler[1];
        JobScheduler scheduler = new JobScheduler(store, List.of(failing("TEST_A", calls)), clock,
                new SchedulerSettings(Duration.ofMillis(50), Duration.ofSeconds(60), Duration.ofHours(24)),
                (run, from, to) -> {
                    transitions.add(new Transition(run.id(), from, to, run));
                    if (to == FAILED && concurrent.isEmpty()) {
                        try {
                            concurrent.add(other.submit(() ->
                                    holder[0].trigger("TEST_A", TriggerType.SCHEDULED, null))
                                    .get(5, TimeUnit.SECONDS));
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    }
                });
        holder[0] = scheduler;
        try {
            JobRun run = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
            scheduler.tick();

            JobRun after = store.run(run.id()).orElseThrow();
            assertEquals(PENDING, after.status(), "the retry must not be stranded in FAILED");
            assertEquals(2, after.attempt());
            assertEquals(1, concurrent.size());
            assertEquals(SKIPPED, concurrent.getFirst().status());
            assertEquals("ALREADY_ACTIVE", concurrent.getFirst().reason());
            assertEquals(1, store.runs("TEST_A").stream().filter(r -> r.status().isActive()).count());
        } finally {
            other.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ crash

    @Test
    @DisplayName("A RUNNING row with a stale heartbeat is ORPHANED, and the job can run again")
    void staleHeartbeatIsOrphaned() {
        define("TEST_A", null, 3);
        UUID stale = insertRun("TEST_A", RUNNING, T0.minusSeconds(61));
        JobScheduler scheduler = scheduler(succeeding("TEST_A"));

        assertEquals(1, scheduler.recoverOrphans());

        assertEquals(ORPHANED, store.run(stale).orElseThrow().status());
        JobRun next = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        assertEquals(PENDING, next.status(), "orphaning releases the one-active-run index");
    }

    @Test
    @DisplayName("A RUNNING row with a live heartbeat is left alone")
    void liveHeartbeatIsUntouched() {
        define("TEST_A", null, 3);
        UUID live = insertRun("TEST_A", RUNNING, T0.minusSeconds(30));
        JobScheduler scheduler = scheduler(succeeding("TEST_A"));

        assertEquals(0, scheduler.recoverOrphans());
        assertEquals(RUNNING, store.run(live).orElseThrow().status());
    }

    @Test
    @DisplayName("A tick recovers orphans before it does anything else")
    void tickRecoversOrphans() {
        define("TEST_A", null, 3);
        UUID stale = insertRun("TEST_A", RUNNING, T0.minusSeconds(120));
        JobScheduler scheduler = scheduler(succeeding("TEST_A"));

        scheduler.tick();

        assertEquals(ORPHANED, store.run(stale).orElseThrow().status());
    }

    // ----------------------------------------------------------------- states

    @Test
    @DisplayName("Re-running a failed job creates a new row and leaves the old one as it was")
    void rerunCreatesNewRow() {
        define("TEST_A", null, 1);
        AtomicInteger calls = new AtomicInteger();
        JobScheduler scheduler = scheduler(failing("TEST_A", calls));

        JobRun failed = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        scheduler.tick();
        JobRun before = store.run(failed.id()).orElseThrow();
        assertEquals(FAILED_TERMINAL, before.status());

        JobRun rerun = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        scheduler.tick();

        assertNotEquals(failed.id(), rerun.id());
        assertEquals(before, store.run(failed.id()).orElseThrow(), "history is not rewritten");
        assertEquals(2, store.runs("TEST_A").size());
    }

    // ---------------------------------------------------------------- trigger

    @Test
    @DisplayName("Manual and scheduled triggers go through identical states")
    void manualAndScheduledAreIdentical() {
        define("TEST_A", null, 3);
        JobScheduler scheduler = scheduler(succeeding("TEST_A"));

        JobRun manual = scheduler.trigger("TEST_A", TriggerType.MANUAL, "admin");
        scheduler.tick();
        JobRun scheduled = scheduler.trigger("TEST_A", TriggerType.SCHEDULED, null);
        scheduler.tick();

        assertEquals(List.of(step(null, PENDING), step(PENDING, RUNNING), step(RUNNING, SUCCEEDED)),
                sequence(manual.id()));
        assertEquals(sequence(manual.id()), sequence(scheduled.id()));
        assertEquals(TriggerType.MANUAL, store.run(manual.id()).orElseThrow().triggerType());
        assertEquals("admin", store.run(manual.id()).orElseThrow().triggeredBy());
        assertEquals(TriggerType.SCHEDULED, store.run(scheduled.id()).orElseThrow().triggerType());
    }

    // ----------------------------------------------------------------- config

    @Test
    @DisplayName("A job disabled mid-run completes; its next trigger is SKIPPED")
    void disabledMidRun() {
        define("TEST_A", null, 3);
        Job disablesItself = job("TEST_A", () -> {
            jdbc.update("UPDATE job_definition SET enabled = false WHERE name = 'TEST_A'");
            return 1;
        });
        JobScheduler scheduler = scheduler(disablesItself);

        JobRun run = scheduler.trigger("TEST_A", TriggerType.MANUAL, null);
        scheduler.tick();
        JobRun next = scheduler.trigger("TEST_A", TriggerType.SCHEDULED, null);

        assertEquals(SUCCEEDED, store.run(run.id()).orElseThrow().status());
        assertEquals(SKIPPED, next.status());
        assertEquals("DISABLED", next.reason());
    }

    // ---------------------------------------------------------------- helpers

    private JobScheduler scheduler(Job... jobs) {
        return new JobScheduler(store, List.of(jobs), clock,
                new SchedulerSettings(Duration.ofMillis(50), Duration.ofSeconds(60), Duration.ofHours(24)),
                (run, from, to) -> transitions.add(new Transition(run.id(), from, to, run)));
    }

    private List<List<JobStatus>> sequence(UUID runId) {
        synchronized (transitions) {
            return transitions.stream()
                    .filter(transition -> transition.runId().equals(runId))
                    .map(transition -> step(transition.from(), transition.to()))
                    .toList();
        }
    }

    private static List<JobStatus> step(JobStatus from, JobStatus to) {
        List<JobStatus> step = new ArrayList<>(2);
        step.add(from);
        step.add(to);
        return step;
    }

    private JobRun only(String jobName) {
        List<JobRun> runs = store.runs(jobName);
        assertEquals(1, runs.size(), runs.toString());
        return runs.getFirst();
    }

    private JobDefinition definition(String name) {
        return store.definition(name).orElseThrow();
    }

    private void define(String name, String dependsOn, int maxAttempts) {
        define(name, dependsOn, maxAttempts, 60_000);
    }

    private void define(String name, String dependsOn, int maxAttempts, int maxDurationMs) {
        jdbc.update("""
                INSERT INTO job_definition
                    (name, enabled, depends_on, max_attempts, backoff_seconds, max_duration_ms)
                VALUES (?, true, ?, ?, 60, ?)
                """, name, dependsOn, maxAttempts, maxDurationMs);
    }

    private void lastSucceeded(String name, Instant at) {
        jdbc.update("UPDATE job_definition SET last_succeeded_at = ? WHERE name = ?",
                Timestamp.from(at), name);
    }

    private UUID insertRun(String jobName, JobStatus status, Instant heartbeat) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO job_run (id, job_name, status, trigger_type, queued_at, started_at,
                                     heartbeat_at, finished_at)
                VALUES (?, ?, ?, 'SCHEDULED', ?, ?, ?, ?)
                """, id, jobName, status.name(), Timestamp.from(heartbeat), Timestamp.from(heartbeat),
                Timestamp.from(heartbeat), status == RUNNING ? null : Timestamp.from(heartbeat));
        return id;
    }

    private static Job succeeding(String name) {
        return job(name, () -> 1);
    }

    private static Job failing(String name, AtomicInteger calls) {
        return job(name, () -> {
            calls.incrementAndGet();
            throw new IllegalStateException("boom");
        });
    }

    @FunctionalInterface
    private interface Work {
        int run() throws Exception;
    }

    private static Job job(String name, Work work) {
        return new Job() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public int run() throws Exception {
                return work.run();
            }
        };
    }
}
