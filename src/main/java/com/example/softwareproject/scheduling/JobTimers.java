package com.example.softwareproject.scheduling;

import org.springframework.scheduling.TaskScheduler;

import java.util.Map;

/**
 * Cron registrations built from job_definition: scheduler.md section 7.
 */
public class JobTimers {

    public JobTimers(TaskScheduler taskScheduler, JobScheduler scheduler) {
    }

    public void register(JobDefinition definition) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** Job name to the cron expression currently registered for it. */
    public Map<String, String> registered() {
        throw new UnsupportedOperationException("not implemented");
    }
}
