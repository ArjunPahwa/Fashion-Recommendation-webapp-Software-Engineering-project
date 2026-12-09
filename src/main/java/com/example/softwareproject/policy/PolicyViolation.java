package com.example.softwareproject.policy;

/**
 * One reason a policy is invalid.
 *
 * `path` locates the problem inside the policy so an administrator can see
 * which part to fix; `code` is stable and machine-readable so the API and the
 * tests can assert on it without depending on message wording.
 */
public record PolicyViolation(String path, String code, String message) {

    static PolicyViolation at(String path, String code, String message) {
        return new PolicyViolation(path, code, message);
    }
}
