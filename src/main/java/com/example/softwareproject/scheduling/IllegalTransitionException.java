package com.example.softwareproject.scheduling;

/** A state change that section 2.1 of the scheduler design does not allow. */
public class IllegalTransitionException extends RuntimeException {

    public IllegalTransitionException(JobStatus from, JobStatus to) {
        super("A job run cannot move from " + from + " to " + to);
    }
}
