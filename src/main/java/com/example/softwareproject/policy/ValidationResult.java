package com.example.softwareproject.policy;

import java.util.List;

/**
 * The outcome of validating one policy.
 *
 * Carries every violation rather than failing on the first. An administrator
 * editing a rule should see all the problems at once, not fix one and
 * resubmit to discover the next.
 */
public record ValidationResult(List<PolicyViolation> violations) {

    public static ValidationResult valid() {
        return new ValidationResult(List.of());
    }

    public boolean isValid() {
        return violations.isEmpty();
    }

    public boolean hasCode(String code) {
        return violations.stream().anyMatch(violation -> violation.code().equals(code));
    }

    public List<String> codes() {
        return violations.stream().map(PolicyViolation::code).sorted().toList();
    }
}
