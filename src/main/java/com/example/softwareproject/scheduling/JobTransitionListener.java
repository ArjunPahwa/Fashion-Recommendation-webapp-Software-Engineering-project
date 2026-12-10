package com.example.softwareproject.scheduling;

/**
 * Told of every state change, including a run's creation (from is null).
 */
@FunctionalInterface
public interface JobTransitionListener {

    void transitioned(JobRun run, JobStatus from, JobStatus to);
}
