package com.example.softwareproject.customer;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * What a customer says about themselves, after registration.
 *
 * The colour and product group are optional: onboarding can be skipped, and
 * a customer may answer one question and not the other. Absent stays absent:
 * nothing writes an empty string, because the policy engine treats null as
 * "no preference" and an empty string as a value that a rule could match.
 *
 * Shopping-for can be changed but not removed. It is required at
 * registration (the author's decision, increment 9), and a PUT replaces
 * every field, so it is required here too. Age stays optional.
 */
public record PreferencesRequest(
        String preferredColour,
        String preferredProductGroup,
        @NotNull @Pattern(regexp = ShoppingFor.PATTERN, message = ShoppingFor.MESSAGE)
        String shoppingFor,
        @Min(16) @Max(120) Integer age) {
}
