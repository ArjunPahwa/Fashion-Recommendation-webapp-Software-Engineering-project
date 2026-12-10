package com.example.softwareproject.scheduling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The scheduler core: docs/design/scheduler.md, as amended in section 11.
 *
 * Decides when a run is created, whether it may start, and what its failure
 * means. It is plain Java, constructed with its store, its jobs and a clock,
 * so its tests drive time by hand and need no application context; the
 * Spring wiring lives in SchedulingConfiguration.
 *
 * Runs execute one at a time on the thread calling tick (section 11.3). The
 * work itself runs on a worker thread only so that the tick can stop waiting
 * at max_duration_ms and keep the heartbeat current while it waits.
 */
public final class JobScheduler {

    private static final Logger log = LoggerFactory.getLogger(JobScheduler.class);

    static final String ALREADY_ACTIVE = "ALREADY_ACTIVE";
    static final String DISABLED = "DISABLED";
    static final String WAITING_FOR_DEPENDENCY = "WAITING_FOR_DEPENDENCY";
    static final String DEPENDENCY_FAILED = "DEPENDENCY_FAILED";
    static final String TIMED_OUT = "TIMED_OUT";
    static final String FAILED = "FAILED";
    static final String HEARTBEAT_STALE = "HEARTBEAT_STALE";

    private final JobStore store;
    private final Map<String, Job> jobs = new LinkedHashMap<>();
    private final Clock clock;
    private final SchedulerSettings settings;
    private final JobTransitionListener listener;
    private final ExecutorService workers = Executors.newCachedThreadPool(work -> {
        Thread thread = new Thread(work, "job-worker");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * Each job's most recent worker. Defect 19: cancelling a timed-out attempt
     * only interrupts its thread, and a job that does not respond keeps
     * running. Its row has already left RUNNING, so the one-active-run index
     * no longer covers it, and only this map knows the work is still going.
     *
     * The value is completed by the worker thread itself as it exits. The
     * Future cannot serve: a cancelled Future reports isDone() at once, while
     * the thread it cancelled may still be running.
     */
    private final Map<String, CompletableFuture<Void>> workInProgress = new ConcurrentHashMap<>();

    public JobScheduler(JobStore store, List<Job> jobs, Clock clock,
                        SchedulerSettings settings, JobTransitionListener listener) {
        this.store = store;
        jobs.forEach(job -> this.jobs.put(job.name(), job));
        this.clock = clock;
        this.settings = settings;
        this.listener = listener;
    }

    /** The names of the jobs this scheduler can run. */
    public List<String> jobNames() {
        return List.copyOf(jobs.keySet());
    }

    // ---------------------------------------------------------------- trigger

    /**
     * Creates a run. Timers and administrators both come here, so the two
     * entry points cannot drift apart (section 7).
     *
     * @return the new PENDING run, or a SKIPPED one saying why not
     * @throws JobNotFoundException if there is no definition or no implementation
     */
    public JobRun trigger(String jobName, TriggerType type, String triggeredBy) {
        JobDefinition definition = store.definition(jobName)
                .filter(found -> jobs.containsKey(found.name()))
                .orElseThrow(() -> new JobNotFoundException(jobName));
        Instant now = clock.instant();

        if (!definition.enabled()) {
            return skip(jobName, type, triggeredBy, now, DISABLED);
        }
        JobRun run = new JobRun(UUID.randomUUID(), jobName, JobStatus.PENDING, 1, type,
                triggeredBy, now, null, null, null, null, null, null, null);
        try {
            store.insertRun(run);
        } catch (DuplicateKeyException activeRunExists) {
            // Section 3: the partial unique index decided, not a prior read.
            return skip(jobName, type, triggeredBy, now, ALREADY_ACTIVE);
        }
        listener.transitioned(run, null, JobStatus.PENDING);
        return run;
    }

    private JobRun skip(String jobName, TriggerType type, String triggeredBy, Instant now, String why) {
        JobRun skipped = new JobRun(UUID.randomUUID(), jobName, JobStatus.SKIPPED, 1, type,
                triggeredBy, now, null, now, null, null, why, null, null);
        store.insertRun(skipped);
        listener.transitioned(skipped, null, JobStatus.SKIPPED);
        return skipped;
    }

    // ------------------------------------------------------------------- tick

    /**
     * One pass: recover orphans, re-check blocked runs, then run each due
     * pending run in turn. Synchronized so ticks never overlap.
     */
    public synchronized void tick() {
        recoverOrphans();

        for (JobRun blocked : store.runsIn(JobStatus.BLOCKED)) {
            Optional<JobDefinition> definition = store.definition(blocked.jobName());
            if (definition.isEmpty()) {
                continue;
            }
            String why = blockReason(definition.get());
            if (why == null) {
                move(blocked, blocked.blocked(JobStatus.PENDING, null));
            } else if (!why.equals(blocked.reason())) {
                // Still blocked, for a different reason: the row says so.
                store.update(blocked.blocked(JobStatus.BLOCKED, why), JobStatus.BLOCKED);
                warnIfDependencyFailed(blocked, why);
            }
        }

        Instant now = clock.instant();
        for (JobRun pending : store.runsIn(JobStatus.PENDING)) {
            if (pending.nextAttemptAt() != null && pending.nextAttemptAt().isAfter(now)) {
                continue;
            }
            Job job = jobs.get(pending.jobName());
            Optional<JobDefinition> definition = store.definition(pending.jobName());
            if (job == null || definition.isEmpty()) {
                log.warn("Run {} is for job {}, which this scheduler cannot run",
                        pending.id(), pending.jobName());
                continue;
            }
            CompletableFuture<Void> previous = workInProgress.get(pending.jobName());
            if (previous != null && !previous.isDone()) {
                // The run stays PENDING and is retried on a later tick. A job
                // that never finishes holds its retries until restart, which
                // is better than two copies writing the same rows.
                log.warn("Run {} of {} waits: an earlier attempt timed out and is still running",
                        pending.id(), pending.jobName());
                continue;
            }
            String why = blockReason(definition.get());
            if (why != null) {
                move(pending, pending.blocked(JobStatus.BLOCKED, why));
                warnIfDependencyFailed(pending, why);
                continue;
            }
            execute(pending, definition.get(), job);
        }
    }

    /**
     * Null when the job may run, otherwise why not. Section 4.1, with the
     * dependency's own terminal failure called out: a run blocked behind it
     * will never start without an administrator, and should say so.
     */
    private String blockReason(JobDefinition definition) {
        if (definition.dependsOn() == null) {
            return null;
        }
        JobDefinition dependency = store.definition(definition.dependsOn()).orElse(null);
        if (dependency != null && DependencyRule.isSatisfied(
                dependency.lastSucceededAt(), definition.lastSucceededAt())) {
            return null;
        }
        boolean failed = store.latestRun(definition.dependsOn())
                .map(run -> run.status() == JobStatus.FAILED_TERMINAL)
                .orElse(false);
        return failed ? DEPENDENCY_FAILED : WAITING_FOR_DEPENDENCY;
    }

    private static void warnIfDependencyFailed(JobRun run, String why) {
        if (DEPENDENCY_FAILED.equals(why)) {
            log.warn("Run {} of {} is blocked behind a dependency that failed terminally",
                    run.id(), run.jobName());
        }
    }

    // -------------------------------------------------------------- execution

    private void execute(JobRun pending, JobDefinition definition, Job job) {
        JobRun running = pending.started(clock.instant());
        if (!move(pending, running)) {
            return;
        }

        CompletableFuture<Void> exited = new CompletableFuture<>();
        workInProgress.put(job.name(), exited);
        Future<Integer> work = workers.submit(() -> {
            try {
                return job.run();
            } finally {
                exited.complete(null);
            }
        });
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(definition.maxDurationMs());
        long heartbeat = settings.heartbeatInterval().toNanos();

        while (true) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                work.cancel(true);
                fail(running, definition, JobStatus.TIMED_OUT, TIMED_OUT,
                        "exceeded " + definition.maxDurationMs() + " ms");
                return;
            }
            try {
                int items = work.get(Math.min(remaining, heartbeat), TimeUnit.NANOSECONDS);
                JobRun succeeded = running.succeeded(clock.instant(), items);
                JobStateMachine.require(running.status(), succeeded.status());
                if (store.succeed(succeeded, running.status())) {
                    listener.transitioned(succeeded, running.status(), succeeded.status());
                }
                return;
            } catch (TimeoutException stillRunning) {
                store.heartbeat(running.id(), clock.instant());
            } catch (ExecutionException failure) {
                Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                fail(running, definition, JobStatus.FAILED, FAILED,
                        cause.getClass().getSimpleName() + ": " + cause.getMessage());
                return;
            } catch (InterruptedException interrupted) {
                work.cancel(true);
                Thread.currentThread().interrupt();
                fail(running, definition, JobStatus.FAILED, FAILED, "scheduler interrupted");
                return;
            }
        }
    }

    /**
     * A failed or timed-out attempt: through FAILED or TIMED_OUT, then back to
     * PENDING after the backoff or on to FAILED_TERMINAL (section 6).
     */
    private void fail(JobRun running, JobDefinition definition,
                      JobStatus status, String why, String failure) {
        Instant at = clock.instant();
        JobRun failed = running.failed(status, why, "attempt " + running.attempt() + ": " + failure);
        Optional<Instant> next = definition.retryPolicy().nextAttemptAt(running.attempt(), at);
        JobRun after = next.map(failed::retried)
                .orElseGet(() -> failed.finished(JobStatus.FAILED_TERMINAL, at, why));
        JobStateMachine.require(running.status(), failed.status());
        JobStateMachine.require(failed.status(), after.status());

        // Defect 20: both moves in one transaction, so the run is never seen
        // in FAILED or TIMED_OUT, where the index would not protect it. The
        // listener hears both transitions, after the commit.
        if (!store.updateTwice(failed, running.status(), after)) {
            log.warn("Run {} left {} before it could move to {}", running.id(), running.status(), status);
            return;
        }
        listener.transitioned(failed, running.status(), failed.status());
        listener.transitioned(after, failed.status(), after.status());
    }

    // ------------------------------------------------------------------ crash

    /**
     * Section 5: a RUNNING row whose heartbeat has gone stale belonged to a
     * process that died. ORPHANED is terminal and releases the index.
     *
     * @return how many runs were orphaned
     */
    public int recoverOrphans() {
        Instant now = clock.instant();
        Instant threshold = now.minus(settings.staleAfter());
        int orphaned = 0;
        for (JobRun running : store.runsIn(JobStatus.RUNNING)) {
            Instant lastSign = running.heartbeatAt() != null ? running.heartbeatAt() : running.startedAt();
            if (lastSign == null || lastSign.isBefore(threshold)) {
                if (move(running, running.finished(JobStatus.ORPHANED, now, HEARTBEAT_STALE))) {
                    orphaned++;
                }
            }
        }
        return orphaned;
    }

    // ---------------------------------------------------------------- helpers

    /** Validates against section 2.1, writes guarded, then tells the listener. */
    private boolean move(JobRun from, JobRun to) {
        JobStateMachine.require(from.status(), to.status());
        if (!store.update(to, from.status())) {
            log.warn("Run {} left {} before it could move to {}", from.id(), from.status(), to.status());
            return false;
        }
        listener.transitioned(to, from.status(), to.status());
        return true;
    }
}
