package com.example.softwareproject.customer;

/**
 * What a customer says about themselves during onboarding.
 *
 * Both fields optional: onboarding can be skipped, and a customer may answer
 * one question and not the other. Absent stays absent — nothing writes an
 * empty string, because the policy engine treats null as "no preference" and
 * an empty string as a value that a rule could match.
 */
public record PreferencesRequest(String preferredColour, String preferredProductGroup) {
}
