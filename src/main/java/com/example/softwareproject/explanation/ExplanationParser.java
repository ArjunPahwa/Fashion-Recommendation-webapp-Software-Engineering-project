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
            explanations.add(explanation(node));
        }
        return List.copyOf(explanations);
    }

    private static GeneratedExplanation explanation(JsonNode node) throws MalformedOutputException {
        if (!node.path("productId").isString() || !node.path("text").isString()
                || !node.path("claims").isArray()) {
            throw new MalformedOutputException("an explanation lacks productId, text or claims");
        }
        List<Claim> claims = new ArrayList<>();
        for (JsonNode claim : node.get("claims")) {
            if (!claim.path("attribute").isString() || !claim.path("value").isString()
                    || !claim.path("count").isIntegralNumber()) {
                throw new MalformedOutputException("a claim lacks attribute, value or an integer count");
            }
            claims.add(new Claim(claim.get("attribute").asString(), claim.get("value").asString(),
                    claim.get("count").asInt()));
        }
        int rank = node.path("rank").isIntegralNumber() ? node.get("rank").asInt() : 0;
        return new GeneratedExplanation(node.get("productId").asString(), rank,
                node.get("text").asString(), List.copyOf(claims));
    }

    private ExplanationParser() {
    }
}
