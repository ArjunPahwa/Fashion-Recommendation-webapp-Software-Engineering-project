package com.example.softwareproject.scheduling;

/**
 * The work a job does. Adding a job is an implementation of this plus a row
 * in job_definition with the same name.
 */
public interface Job {

    String name();

    /**
     * Does the work and returns how many items it processed. Any exception is
     * a failed attempt. Long-running work should respond to interruption,
     * which is how a timeout stops it.
     */
    int run() throws Exception;
}
