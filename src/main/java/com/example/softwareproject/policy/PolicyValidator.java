package com.example.softwareproject.policy;

/**
 * Rejects a policy that cannot be evaluated meaningfully, before it is stored
 * and again when it is loaded.
 *
 * Specified in docs/design/policy-engine.md sections 3.1 to 3.5.
 *
 * Why this is code rather than a JSON Schema document: roughly half the rules
 * are cross-field. Whether GT is legal depends on the type of the field named
 * in the same condition; which actions are legal depends on the policy's scope
 * and type. JSON Schema cannot express those, so a schema document would check
 * the easy half and leave the half that actually matters unchecked. The rule
 * list here is the schema, stated once, in the language that can enforce all
 * of it.
 *
 * Not yet implemented: the tests in PolicyValidatorTest are written first and
 * must fail before any logic is added here.
 */
public final class PolicyValidator {

    public ValidationResult validate(Policy policy) {
        throw new UnsupportedOperationException("not implemented yet");
    }
}
