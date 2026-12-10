package com.example.softwareproject.scheduling;

/**
 * The allowed transitions between job run states: scheduler.md section 2.1.
 */
public final class JobStateMachine {

    private JobStateMachine() {
    }

    public static boolean allows(JobStatus from, JobStatus to) {
        throw new UnsupportedOperationException("not implemented");
    }

    public static void require(JobStatus from, JobStatus to) {
        throw new UnsupportedOperationException("not implemented");
    }
}
