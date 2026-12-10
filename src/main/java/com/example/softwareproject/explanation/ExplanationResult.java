package com.example.softwareproject.explanation;

import java.util.List;

/**
 * Explanations for a list of products, in its order.
 *
 * fallback is null when the model was asked and answered, and otherwise says
 * why every explanation is a template, so the response can say why rather
 * than only that it holds templates. A result with a fallback is cached only
 * briefly, so the model is asked again soon.
 */
public record ExplanationResult(List<Explanation> explanations, Fallback fallback) {

    public enum Fallback {
        /** The model could not be reached. */
        MODEL_UNAVAILABLE,
        /** The generation queue was full (defect 28). */
        BUSY,
        /** Generation failed with an error of the application's own (defect 30). */
        GENERATION_FAILED
    }

    public boolean modelUnavailable() {
        return fallback == Fallback.MODEL_UNAVAILABLE;
    }
}
