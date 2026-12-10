package com.example.softwareproject.scheduling;

/**
 * The ten states of a job run: docs/design/scheduler.md section 2.
 */
public enum JobStatus {
    PENDING, BLOCKED, RUNNING, SUCCEEDED, FAILED, FAILED_TERMINAL,
    TIMED_OUT, ORPHANED, SKIPPED, CANCELLED;

    /** No transition leaves a terminal state. */
    public boolean isTerminal() {
        throw new UnsupportedOperationException("not implemented");
    }

    /** The states the one-active-run index covers. */
    public boolean isActive() {
        throw new UnsupportedOperationException("not implemented");
    }
}
