package com.example.softwareproject.explanation;

import java.util.List;
import java.util.UUID;

/** One row of explanation_attempt: section 7. */
public record AttemptRecord(
        UUID customerId,
        String productId,
        int attempt,
        Outcome outcome,
        List<Integer> violations,
        long latencyMs,
        String modelName,
        String promptVersion) {

    public enum Outcome {
        VALID, INVALID, MALFORMED, TIMEOUT
    }
}
