package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.PolicyApplication;

/**
 * One policy effect on one product, as the API shows it to an administrator.
 *
 * A response of its own rather than the policy engine's PolicyApplication
 * (CLAUDE.md section 2b, defect 23): the evaluator's record can change without
 * changing the API. The JSON is the same as it was.
 */
public record PolicyApplicationResponse(
        String productId,
        String policyId,
        PolicyApplication.Effect effect,
        Double value) {

    static PolicyApplicationResponse from(PolicyApplication application) {
        return new PolicyApplicationResponse(application.productId(), application.policyId(),
                application.effect(), application.value());
    }
}
