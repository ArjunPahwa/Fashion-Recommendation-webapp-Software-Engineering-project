package com.example.softwareproject.policy;

import java.util.List;

/**
 * The outcome of the post-ranking phase: the products to return, and every
 * policy effect that produced them.
 */
public record PostRankingEvaluation(
        List<String> productIds,
        List<PolicyApplication> applications,
        List<CapOverride> overrides) {

    /**
     * A CAP_PER_CATEGORY policy that matched but lost to an earlier one.
     *
     * Its own record rather than a PolicyApplication, for the reason
     * SourceSelection gives: this effect is about a policy and a whole
     * request, and has no product to name. A record whose first field would
     * have to be null is the wrong shape for it.
     */
    public record CapOverride(String policyId, int limit) {
    }
}
