package com.example.softwareproject.explanation;

import java.util.List;
import java.util.UUID;

/** Generate, validate, retry, fall back: section 5. */
public final class ExplanationWorkflow {

    public static final int MAX_ATTEMPTS = 3;

    public ExplanationWorkflow(ExplanationModel model, AttemptRecorder recorder) {
    }

    /** @param evidence one entry per product, in rank order */
    public ExplanationResult explain(UUID customerId, List<Evidence> evidence) {
        throw new UnsupportedOperationException("not implemented");
    }
}
