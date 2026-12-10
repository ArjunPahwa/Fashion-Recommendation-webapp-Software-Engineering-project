package com.example.softwareproject.explanation;

import java.util.List;

/**
 * Explanations for a list of products, in its order. modelUnavailable is set
 * when the model could not be reached, so the response can say why it holds
 * templates rather than only that it does.
 */
public record ExplanationResult(List<Explanation> explanations, boolean modelUnavailable) {
}
