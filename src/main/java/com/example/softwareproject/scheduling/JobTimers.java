package com.example.softwareproject.scheduling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronTrigger;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ScheduledFuture;

/**
 * Cron registrations built from job_definition: scheduler.md section 7.
 *
 * Not Spring's @Scheduled: that would compile the schedule in, and the
 * schedule is configuration an administrator changes without a redeploy.
 * Registering a definition replaces whatever was registered for its job, so
 * the same call serves startup and every later edit.
 *
 * A timer firing does nothing but trigger, exactly as an administrator would.
 */
public class JobTimers {

    private static final Logger log = LoggerFactory.getLogger(JobTimers.class);

    private record Registration(String cron, ScheduledFuture<?> future) {
    }

    private final TaskScheduler taskScheduler;
    private final JobScheduler scheduler;
    private final Map<String, Registration> registrations = new TreeMap<>();

    public JobTimers(TaskScheduler taskScheduler, JobScheduler scheduler) {
        this.taskScheduler = taskScheduler;
        this.scheduler = scheduler;
    }

    public synchronized void register(JobDefinition definition) {
        Registration previous = registrations.remove(definition.name());
        if (previous != null) {
            previous.future().cancel(false);
        }
        if (!definition.enabled() || definition.cronExpression() == null) {
            return;
        }
        String name = definition.name();
        ScheduledFuture<?> future = taskScheduler.schedule(
                () -> fire(name), trigger(definition.cronExpression()));
        registrations.put(name, new Registration(definition.cronExpression(), future));
        log.info("Job {} scheduled at '{}'", name, definition.cronExpression());
    }

    /** The trigger for a cron expression. Not yet pinned to a zone. */
    static CronTrigger trigger(String cron) {
        return new CronTrigger(cron);
    }

    /** Job name to the cron expression currently registered for it. */
    public synchronized Map<String, String> registered() {
        Map<String, String> registered = new TreeMap<>();
        registrations.forEach((name, registration) -> registered.put(name, registration.cron()));
        return registered;
    }

    private void fire(String name) {
        try {
            scheduler.trigger(name, TriggerType.SCHEDULED, null);
        } catch (RuntimeException e) {
            // A timer thread that throws stops firing for good. Logged and
            // swallowed so one bad trigger does not silently end a schedule.
            log.error("Scheduled trigger of {} failed", name, e);
        }
    }
}
