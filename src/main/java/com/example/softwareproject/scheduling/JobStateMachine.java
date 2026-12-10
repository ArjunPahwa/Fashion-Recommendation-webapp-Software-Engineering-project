package com.example.softwareproject.scheduling;

/**
 * The allowed transitions between job run states: scheduler.md section 2.1.
 */
public final class JobStateMachine {

    private JobStateMachine() {
    }

    /**
     * Written as an exhaustive switch over the source state, so that a state
     * added to JobStatus without deciding where it may go is a compile error
     * rather than a state nothing can leave.
     */
    public static boolean allows(JobStatus from, JobStatus to) {
        return switch (from) {
            case PENDING -> to == JobStatus.BLOCKED || to == JobStatus.RUNNING;
            case BLOCKED -> to == JobStatus.PENDING;
            case RUNNING -> to == JobStatus.SUCCEEDED || to == JobStatus.FAILED
                    || to == JobStatus.TIMED_OUT || to == JobStatus.ORPHANED
                    || to == JobStatus.CANCELLED;
            case FAILED, TIMED_OUT -> to == JobStatus.PENDING || to == JobStatus.FAILED_TERMINAL;
            case SUCCEEDED, FAILED_TERMINAL, ORPHANED, SKIPPED, CANCELLED -> false;
        };
    }

    public static void require(JobStatus from, JobStatus to) {
        if (!allows(from, to)) {
            throw new IllegalTransitionException(from, to);
        }
    }
}
