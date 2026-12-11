package com.example.softwareproject.policy;

import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * One policy with its definition, for the edit screen (increment 8, phase 3,
 * by the author's decision). The list returns PolicyResponse, which carries
 * no definition: a list is a list.
 *
 * The definition is the stored JSON as a plain tree of maps and lists, not
 * parsed by the codec, so that a policy which no longer validates is still
 * returned in full. That is the policy an administrator most needs to read.
 * Typed as Object for the same reason the requests take Object: the shape is
 * the validator's to judge, not the mapper's.
 */
public record PolicyDetailResponse(
        String id,
        String name,
        Policy.Scope scope,
        Policy.Type type,
        int priority,
        boolean enabled,
        int version,
        boolean usable,
        List<PolicyResponse.ViolationResponse> violations,
        Object definition) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    static PolicyDetailResponse from(PolicyStore.StoredPolicy stored) {
        return new PolicyDetailResponse(
                stored.id(), stored.name(), stored.scope(), stored.type(),
                stored.priority(), stored.enabled(), stored.version(), stored.usable(),
                stored.violations().stream().map(PolicyResponse.ViolationResponse::from).toList(),
                stored.definition() == null ? null : JSON.readValue(stored.definition(), Object.class));
    }
}
