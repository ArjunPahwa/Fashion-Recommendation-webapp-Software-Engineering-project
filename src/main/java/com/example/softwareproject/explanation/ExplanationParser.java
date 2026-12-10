package com.example.softwareproject.explanation;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the model's JSON into explanations, or says why it cannot.
 *
 * Strict on purpose: a missing field is malformed rather than defaulted. A
 * claim without a count read as a claim of zero would turn a model's omission
 * into a statement about the customer.
 */
public final class ExplanationParser {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static List<GeneratedExplanation> parse(String raw) throws MalformedOutputException {
        throw new UnsupportedOperationException("defect 21: section 12.1 contract not yet implemented");
    }

    private ExplanationParser() {
    }
}
