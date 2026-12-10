package com.example.softwareproject.explanation;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Explanations for a list of products. While PENDING there are none. When
 * they are templates, reason says why, so the client can say so (CLAUDE.md
 * section 7): LLM_UNAVAILABLE, EXPLANATIONS_BUSY (the queue was full) or
 * GENERATION_FAILED.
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
                reason(result.fallback()));
    }

    private static String reason(ExplanationResult.Fallback fallback) {
        if (fallback == null) {
            return null;
        }
        return switch (fallback) {
            case MODEL_UNAVAILABLE -> "LLM_UNAVAILABLE";
            case BUSY -> "EXPLANATIONS_BUSY";
            case GENERATION_FAILED -> "GENERATION_FAILED";
        };
    }
}
