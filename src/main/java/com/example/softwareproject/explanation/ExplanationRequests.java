package com.example.softwareproject.explanation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;

/** Asynchronous generation behind the section 6.1 cache key. */
public final class ExplanationRequests {

    public enum Status {
        READY, PENDING
    }

    public ExplanationRequests(ExplanationWorkflow workflow, String modelName, Executor executor) {
    }

    /** Starts generation if nothing is cached or in flight, and says which. */
    public Status request(UUID customerId, List<Evidence> evidence) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** The result, if generation has finished. */
    public Optional<ExplanationResult> ready(UUID customerId, List<Evidence> evidence) {
        throw new UnsupportedOperationException("not implemented");
    }

    public static String key(UUID customerId, List<Evidence> evidence, String promptVersion, String modelName) {
        throw new UnsupportedOperationException("not implemented");
    }
}
