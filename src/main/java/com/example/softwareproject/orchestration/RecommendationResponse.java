package com.example.softwareproject.orchestration;

import com.example.softwareproject.explanation.ExplanationRequests;
import com.fasterxml.jackson.annotation.JsonInclude;

import com.example.softwareproject.catalog.ProductResponse;
import com.example.softwareproject.policy.Candidate;
import com.example.softwareproject.policy.PolicyApplication;
import com.example.softwareproject.policy.PostRankingEvaluation;

import java.util.List;

/**
 * One recommendation request's answer, as the frontend receives it.
 *
 * `applications` is null for a customer and omitted from the JSON, rather than
 * an empty list. An empty list would be ambiguous: it could mean no policy
 * fired or it could mean the caller may not be told, and the difference
 * matters to anyone debugging a rule that appears to do nothing.
 *
 * Degradation travels with the result for the same reason it does on
 * Recommendations: a cold-start account getting popularity alone is a correct
 * outcome, and the view can say so instead of looking broken.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RecommendationResponse(
        List<ProductResponse> products,
        List<Candidate.Source> sourcesUsed,
        List<Candidate.Source> sourcesEmpty,
        List<Candidate.Source> sourcesFailed,
        boolean degraded,
        String reason,
        List<PolicyApplication> applications,
        List<PostRankingEvaluation.CapOverride> overrides,
        ExplanationRequests.Status explanationStatus) {
}
