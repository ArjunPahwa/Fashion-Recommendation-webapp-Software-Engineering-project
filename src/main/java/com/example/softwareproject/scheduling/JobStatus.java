package com.example.softwareproject.scheduling;

/**
 * The ten states of a job run: docs/design/scheduler.md section 2.
 */
public enum JobStatus {
    PENDING, BLOCKED, RUNNING, SUCCEEDED, FAILED, FAILED_TERMINAL,
    TIMED_OUT, ORPHANED, SKIPPED, CANCELLED;

    /** No transition leaves a terminal state. */
    public boolean isTerminal() {
        return switch (this) {
            case SUCCEEDED, FAILED_TERMINAL, ORPHANED, SKIPPED, CANCELLED -> true;
            case PENDING, BLOCKED, RUNNING, FAILED, TIMED_OUT -> false;
        };
    }

    /** The states the one-active-run index covers. */
    public boolean isActive() {
        return this == PENDING || this == BLOCKED || this == RUNNING;
    }
}
