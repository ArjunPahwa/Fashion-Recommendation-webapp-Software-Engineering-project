package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.PostRankingEvaluation;

/**
 * A cap that matched but lost to an earlier one, as the API shows it to an
 * administrator: a response of its own (CLAUDE.md section 2b, defect 23).
 */
public record CapOverrideResponse(String policyId, int limit) {

    static CapOverrideResponse from(PostRankingEvaluation.CapOverride override) {
        return new CapOverrideResponse(override.policyId(), override.limit());
    }
}
