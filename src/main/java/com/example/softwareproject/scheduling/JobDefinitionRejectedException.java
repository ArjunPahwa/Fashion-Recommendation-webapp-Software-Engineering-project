package com.example.softwareproject.scheduling;

import java.util.Map;

/** A definition edit that would leave the configuration unusable. */
public class JobDefinitionRejectedException extends RuntimeException {

    private final Map<String, String> details;

    public JobDefinitionRejectedException(String job, Map<String, String> details) {
        super("The definition of " + job + " was not saved");
        this.details = Map.copyOf(details);
    }

    public Map<String, String> details() {
        return details;
    }
}
