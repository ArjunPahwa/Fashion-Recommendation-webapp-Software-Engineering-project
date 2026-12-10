package com.example.softwareproject.explanation;

import java.util.List;
import java.util.Map;

/** The prompts of section 5. */
public final class PromptBuilder {

    /** Part of the cache key: a change to the prompt must not serve old output. */
    public static final String PROMPT_VERSION = "v1";

    public static String initial(List<Evidence> evidence) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** For the failures only, with each violation named and the evidence restated. */
    public static String retry(List<Evidence> evidence, Map<String, List<Violation>> violations) {
        throw new UnsupportedOperationException("not implemented");
    }

    private PromptBuilder() {
    }
}
