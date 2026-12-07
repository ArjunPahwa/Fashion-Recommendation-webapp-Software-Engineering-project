package com.example.softwareproject.policy;

import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Reads and writes policies, and is the only place that decides what to do
 * with a stored policy that cannot be used.
 *
 * Part of stories S-21 and S-25.
 */
@Service
public class PolicyStore {

    /**
     * Validates and stores a policy. Nothing is written unless the policy is
     * valid, so a rejected policy leaves no row behind.
     */
    public ValidationResult save(Policy policy) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    /**
     * Every enabled policy that can be read and is legal, plus the ones that
     * were skipped and why. A policy is never partially applied.
     */
    public LoadResult loadEnabled() {
        throw new UnsupportedOperationException("not implemented yet");
    }

    /** The outcome of a load: what is usable, and what was set aside. */
    public record LoadResult(List<Policy> policies, List<SkippedPolicy> skipped) {
    }

    /** A stored policy that could not be used, kept so it can be reported. */
    public record SkippedPolicy(String policyId, List<PolicyViolation> violations) {
    }
}
