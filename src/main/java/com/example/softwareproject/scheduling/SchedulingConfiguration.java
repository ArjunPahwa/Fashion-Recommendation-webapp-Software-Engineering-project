package com.example.softwareproject.scheduling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Wires the plain-Java scheduler into the application: the real jobs, the
 * system clock, a logging listener, cron timers and the tick.
 *
 * The tick (app.scheduler.tick-enabled) and the cron timers
 * (app.scheduler.timers-enabled) can each be switched off, and the test
 * configuration switches off both, so that nothing runs that a test did not
 * ask for. SchedulerTimersTest switches the timers back on to test them.
 */
@Configuration
class SchedulingConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SchedulingConfiguration.class);

    @Bean
    JobScheduler jobScheduler(JobStore store, List<Job> jobs) {
        return new JobScheduler(store, jobs, Clock.systemUTC(), SchedulerSettings.defaults(),
                (run, from, to) -> log.info("Job run {} of {}: {} -> {}{}",
                        run.id(), run.jobName(), from, to,
                        run.reason() == null ? "" : " (" + run.reason() + ")"));
    }

    @Bean
    ThreadPoolTaskScheduler jobTaskScheduler() {
        ThreadPoolTaskScheduler taskScheduler = new ThreadPoolTaskScheduler();
        taskScheduler.setPoolSize(2);
        taskScheduler.setThreadNamePrefix("job-timer-");
        taskScheduler.setRemoveOnCancelPolicy(true);
        return taskScheduler;
    }

    @Bean
    JobTimers jobTimers(ThreadPoolTaskScheduler jobTaskScheduler, JobScheduler jobScheduler,
                        @Value("${app.scheduler.timers-enabled}") boolean timersEnabled) {
        return new JobTimers(jobTaskScheduler, jobScheduler, timersEnabled);
    }

    @Bean
    SchedulerStartup schedulerStartup(JobStore store, JobScheduler scheduler, JobTimers timers,
                                      ThreadPoolTaskScheduler jobTaskScheduler,
                                      @Value("${app.scheduler.tick-enabled}") boolean tickEnabled,
                                      @Value("${app.scheduler.tick-ms}") long tickMs) {
        return new SchedulerStartup(store, scheduler, timers, jobTaskScheduler, tickEnabled, tickMs);
    }

    record SchedulerStartup(JobStore store, JobScheduler scheduler, JobTimers timers,
                            ThreadPoolTaskScheduler taskScheduler, boolean tickEnabled, long tickMs) {

        @EventListener(ApplicationReadyEvent.class)
        public void start() {
            List<JobDefinition> definitions = store.definitions();
            Set<String> defined = definitions.stream().map(JobDefinition::name).collect(Collectors.toSet());
            Set<String> implemented = Set.copyOf(scheduler.jobNames());
            // Either half of a job without the other is a configuration
            // mistake that would otherwise surface only as a 404 on trigger.
            defined.stream().filter(name -> !implemented.contains(name))
                    .forEach(name -> log.warn("Job {} has a definition and no implementation", name));
            implemented.stream().filter(name -> !defined.contains(name))
                    .forEach(name -> log.warn("Job {} has an implementation and no definition", name));

            definitions.forEach(timers::register);
            if (tickEnabled) {
                taskScheduler.scheduleWithFixedDelay(() -> {
                    try {
                        scheduler.tick();
                    } catch (RuntimeException e) {
                        log.error("Scheduler tick failed", e);
                    }
                }, Duration.ofMillis(tickMs));
            } else {
                log.info("Scheduler tick is disabled; runs are queued but not executed");
            }
        }
    }
}
