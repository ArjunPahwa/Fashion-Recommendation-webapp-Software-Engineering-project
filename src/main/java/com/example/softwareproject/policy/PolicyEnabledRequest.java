package com.example.softwareproject.policy;

import jakarta.validation.constraints.NotNull;

/**
 * Turning one policy on or off. The id comes from the path, not the body.
 *
 * `version` is required for the same reason PolicyUpdateRequest requires it:
 * without it the last write wins silently, and two administrators looking at
 * the same list would overwrite each other with no sign that it happened.
 *
 * There is no definition here, which is the point of the endpoint. A list
 * screen has no definition to send, and making it send one would mean a bug
 * in the view could rewrite a rule while flipping a switch.
 */
public record PolicyEnabledRequest(
        @NotNull Boolean enabled,
        @NotNull Integer version) {
}
