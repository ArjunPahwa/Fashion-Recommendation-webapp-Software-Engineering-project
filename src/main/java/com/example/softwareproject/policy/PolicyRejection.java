package com.example.softwareproject.policy;

import java.util.List;

/**
 * Why a submitted policy was refused.
 *
 * A body of its own rather than the shared ApiError, which carries its detail
 * as a Map keyed by field. Two violations can share a path — a condition that
 * is wrong in two ways — so a map would silently drop one, and an
 * administrator fixing a policy needs the whole list.
 */
public record PolicyRejection(
        String error, List<PolicyResponse.ViolationResponse> violations) {
}
