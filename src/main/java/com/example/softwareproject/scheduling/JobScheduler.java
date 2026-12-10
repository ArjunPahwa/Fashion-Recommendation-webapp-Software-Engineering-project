package com.example.softwareproject.scheduling;

import java.time.Clock;
import java.util.List;

/**
 * The scheduler core.
 */
public final class JobScheduler {

    public JobScheduler(JobStore store, List<Job> jobs, Clock clock,
                        SchedulerSettings settings, JobTransitionListener listener) {
    }

    public JobRun trigger(String jobName, TriggerType type, String triggeredBy) {
        throw new UnsupportedOperationException("not implemented");
    }

    public void tick() {
        throw new UnsupportedOperationException("not implemented");
    }

    public int recoverOrphans() {
        throw new UnsupportedOperationException("not implemented");
    }
}
