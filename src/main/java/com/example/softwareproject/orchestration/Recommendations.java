package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.Candidate;
import com.example.softwareproject.policy.PolicyApplication;
import com.example.softwareproject.policy.PostRankingEvaluation;

import java.util.List;
import java.util.Map;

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
 *
 * `sourcesFailed` names the sources that threw or ran out of time
 * (orchestrator.md section 5.1): recorded and left out of fusion, never an
 * error for the request.
 *
 * `stageNanos` is how long each pipeline stage took, in pipeline order, for
 * the per-stage latency measurement CLAUDE.md section 7 requires. Internal:
 * it is not part of the HTTP response.
 *
 * `overrides` carries the caps that matched but lost to an earlier one. A
 * policy that was enabled and did nothing is the confusion the whole engine is
 * built to prevent, so it travels with the result rather than only reaching a
 * log nobody reads.
 */
public record Recommendations(
        List<String> products,
        List<PolicyApplication> applications,
        List<PostRankingEvaluation.CapOverride> overrides,
        List<Candidate.Source> sourcesUsed,
        List<Candidate.Source> sourcesEmpty,
        List<Candidate.Source> sourcesFailed,
        boolean degraded,
        String reason,
        Map<String, Long> stageNanos) {
}
