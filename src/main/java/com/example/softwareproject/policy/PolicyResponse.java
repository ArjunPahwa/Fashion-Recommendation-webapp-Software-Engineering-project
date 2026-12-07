package com.example.softwareproject.policy;

import java.util.List;

/**
 * A stored policy as the administration API reports it.
 *
 * `usable` and `violations` are part of the response on purpose: a policy
 * stored broken has to be visible in order to be fixed, so it is listed with
 * the reasons rather than dropped from the list.
 */
public record PolicyResponse(
        String id,
        String name,
        Policy.Scope scope,
        Policy.Type type,
        int priority,
        boolean enabled,
        int version,
        boolean usable,
        List<ViolationResponse> violations) {

    static PolicyResponse from(PolicyStore.StoredPolicy stored) {
        return new PolicyResponse(
                stored.id(), stored.name(), stored.scope(), stored.type(),
                stored.priority(), stored.enabled(), stored.version(), stored.usable(),
                stored.violations().stream().map(ViolationResponse::from).toList());
    }

    /** A violation in the shape the API returns it. */
    public record ViolationResponse(String path, String code, String message) {

        static ViolationResponse from(PolicyViolation violation) {
            return new ViolationResponse(
                    violation.path(), violation.code(), violation.message());
        }
    }
}
