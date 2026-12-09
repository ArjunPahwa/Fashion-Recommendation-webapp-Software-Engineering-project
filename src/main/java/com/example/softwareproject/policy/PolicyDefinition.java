package com.example.softwareproject.policy;

/**
 * The part of a policy stored as JSON: its condition group and its action.
 *
 * Separate from Policy because the rest of a policy's fields are ordinary
 * columns. Only `when` and `then` have a shape that does not fit a column,
 * and they are what the jsonb `definition` column holds.
 */
public record PolicyDefinition(ConditionGroup when, PolicyAction then) {
}
