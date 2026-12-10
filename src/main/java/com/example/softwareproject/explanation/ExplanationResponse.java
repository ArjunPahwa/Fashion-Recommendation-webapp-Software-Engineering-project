package com.example.softwareproject.explanation;

/** One explanation as the API publishes it. */
public record ExplanationResponse(String productId, String text, Explanation.Source source, int attempts) {

    static ExplanationResponse from(Explanation explanation) {
        return new ExplanationResponse(explanation.productId(), explanation.text(),
                explanation.source(), explanation.attempts());
    }
}
