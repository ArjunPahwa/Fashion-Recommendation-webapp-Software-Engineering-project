package com.example.softwareproject.explanation;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the model's JSON into explanations, or says why it cannot.
 *
 * Strict on purpose: a missing field is malformed rather than defaulted.
 * The text is read as written, placeholders included (section 12.1).
 */
public final class ExplanationParser {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static List<GeneratedExplanation> parse(String raw) throws MalformedOutputException {
        JsonNode root;
        try {
            root = JSON.readTree(raw == null ? "" : raw);
        } catch (Exception e) {
            throw new MalformedOutputException("not JSON", e);
        }
        if (root == null || !root.isObject() || !root.path("explanations").isArray()) {
            throw new MalformedOutputException("no explanations array");
        }
        JsonNode array = root.get("explanations");
        if (array.isEmpty()) {
            throw new MalformedOutputException("the explanations array is empty");
        }
        List<GeneratedExplanation> explanations = new ArrayList<>();
        for (JsonNode node : array) {
            if (!node.path("productId").isString() || !node.path("text").isString()) {
                throw new MalformedOutputException("an explanation lacks productId or text");
            }
            // A claims field from the old contract is not read: section 12.1,
            // the placeholders are the claims and the server supplies the facts.
            int rank = node.path("rank").isIntegralNumber() ? node.get("rank").asInt() : 0;
            explanations.add(new GeneratedExplanation(node.get("productId").asString(), rank,
                    node.get("text").asString()));
        }
        return List.copyOf(explanations);
    }

    private ExplanationParser() {
    }
}
