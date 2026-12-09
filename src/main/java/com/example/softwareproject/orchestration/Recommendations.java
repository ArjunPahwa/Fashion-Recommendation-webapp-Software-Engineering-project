package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.Candidate;
import com.example.softwareproject.policy.PolicyApplication;

import java.util.List;

/**
 * The outcome of one recommendation request.
 *
 * Degradation is part of the result rather than something only the logs know.
 * orchestrator.md section 5.2 is explicit that silent degradation is a defect:
 * if the system returns worse recommendations than it should, it says so. An
 * empty list with `degraded` set and a reason is a legitimate outcome of a
 * correctly working system under failure, not an error.
 *
 * `applications` carries every policy effect that produced this order, so the
 * answer can be explained without re-running anything.
 */
public record Recommendations(
        List<String> products,
        List<PolicyApplication> applications,
        List<Candidate.Source> sourcesUsed,
        List<Candidate.Source> sourcesEmpty,
        boolean degraded,
        String reason) {
}
