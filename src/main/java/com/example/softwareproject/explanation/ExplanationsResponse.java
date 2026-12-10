package com.example.softwareproject.explanation;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Explanations for a list of products. While PENDING there are none. When
 * the model could not be reached, reason is LLM_UNAVAILABLE, so the client
 * can say why it is showing templates (CLAUDE.md section 7).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ExplanationsResponse(
        ExplanationRequests.Status status,
        List<ExplanationResponse> explanations,
        String reason) {

    static ExplanationsResponse pending() {
        return new ExplanationsResponse(ExplanationRequests.Status.PENDING, null, null);
    }

    static ExplanationsResponse from(ExplanationResult result) {
        return new ExplanationsResponse(ExplanationRequests.Status.READY,
                result.explanations().stream().map(ExplanationResponse::from).toList(),
                result.modelUnavailable() ? "LLM_UNAVAILABLE" : null);
    }
}
