package com.example.softwareproject.scheduling;

/** A job name with no definition, or a definition with no implementation. */
public class JobNotFoundException extends RuntimeException {

    public JobNotFoundException(String name) {
        super("No job named " + name);
    }
}
