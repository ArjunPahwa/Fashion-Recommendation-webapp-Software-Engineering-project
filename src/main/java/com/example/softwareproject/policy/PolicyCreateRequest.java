package com.example.softwareproject.policy;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * A policy as an administrator submits it.
 *
 * `definition` is deliberately typed as Object. The request mapper binds it to
 * a plain Map, which PolicyDefinitionCodec.readParsed consumes directly — so
 * the submitted definition reaches the codec with every key it was sent with,
 * including misspelled ones, and no JSON library type appears anywhere in the
 * project's own code. Typing it as a definition object instead would let the
 * mapper silently drop an unknown key, which is the one thing the codec exists
 * to prevent.
 *
 * Every other field is required rather than defaulted. The mapper ignores
 * unknown keys, so a misspelled `priority` would otherwise be stored as 0 — a
 * policy that evaluates in the wrong order and looks correct.
 */
public record PolicyCreateRequest(
        @NotBlank String id,
        @NotBlank String name,
        @NotNull Policy.Scope scope,
        @NotNull Policy.Type type,
        @NotNull Integer priority,
        @NotNull Boolean enabled,
        @NotNull Object definition) {
}
