package com.example.softwareproject.policy;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * A policy edit. The id comes from the path, not the body.
 *
 * `version` is the version the administrator was looking at when they edited.
 * It is required: without it the last write would silently win, which is the
 * gap PolicyStore.save still has and this request closes.
 */
public record PolicyUpdateRequest(
        @NotBlank String name,
        @NotNull Policy.Scope scope,
        @NotNull Policy.Type type,
        @NotNull Integer priority,
        @NotNull Boolean enabled,
        @NotNull Integer version,
        @NotNull Object definition) {
}
