package com.example.softwareproject.policy;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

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
 * list here is the schema, stated once, in a language that can enforce all of
 * it.
 *
 * Two behaviours matter as much as the rules themselves. Every violation is
 * reported rather than the first, because an administrator editing a rule
 * should see all the problems at once. And `enabled` is ignored: a policy
 * stored broken but disabled would fail the moment somebody enabled it, which
 * is the worst possible time to find out.
 */
public final class PolicyValidator {

    /** Lowercase slug. Policy ids appear in URLs, logs and attribution rows. */
    private static final Pattern ID_PATTERN = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");
    private static final int MAX_ID_LENGTH = 64;

    private static final double MIN_MAGNITUDE_EXCLUSIVE = 0.0;
    private static final double MAX_MAGNITUDE_INCLUSIVE = 1.0;

    /** Operators that order their operands, and so need a numeric field. */
    private static final Set<Condition.Operator> ORDERING_OPERATORS = EnumSet.of(
            Condition.Operator.GT, Condition.Operator.GTE,
            Condition.Operator.LT, Condition.Operator.LTE);

    /** Operators whose value is a list rather than a scalar. */
    private static final Set<Condition.Operator> LIST_OPERATORS = EnumSet.of(
            Condition.Operator.IN, Condition.Operator.NOT_IN);

    public ValidationResult validate(Policy policy) {
        if (policy == null) {
            return new ValidationResult(List.of(PolicyViolation.at(
                    "policy", "policy.missing", "No policy was supplied")));
        }

        List<PolicyViolation> violations = new ArrayList<>();
        validateIdentity(policy, violations);
        validateConditions(policy, violations);
        validateAction(policy, violations);
        return new ValidationResult(List.copyOf(violations));
    }

    // ---------------------------------------------------------------- identity

    private void validateIdentity(Policy policy, List<PolicyViolation> violations) {
        String id = policy.id();
        if (id == null || id.isBlank()) {
            violations.add(PolicyViolation.at("id", "id.blank",
                    "A policy needs an id"));
        } else if (id.length() > MAX_ID_LENGTH || !ID_PATTERN.matcher(id).matches()) {
            // Checked only when non-blank, so a blank id produces one
            // violation rather than two descriptions of the same problem.
            violations.add(PolicyViolation.at("id", "id.format",
                    "A policy id must be a lowercase slug of at most "
                    + MAX_ID_LENGTH + " characters, such as no-repurchase"));
        }

        if (policy.name() == null || policy.name().isBlank()) {
            violations.add(PolicyViolation.at("name", "name.blank",
                    "A policy needs a name an administrator will recognise"));
        }
        if (policy.scope() == null) {
            violations.add(PolicyViolation.at("scope", "scope.missing",
                    "A policy needs a scope"));
        }
        if (policy.type() == null) {
            violations.add(PolicyViolation.at("type", "type.missing",
                    "A policy needs a type"));
        }
    }

    // -------------------------------------------------------------- conditions

    private void validateConditions(Policy policy, List<PolicyViolation> violations) {
        ConditionGroup group = policy.when();
        if (group == null) {
            violations.add(PolicyViolation.at("when", "when.missing",
                    "A policy needs a condition group"));
            return;
        }
        if (group.mode() == null) {
            violations.add(PolicyViolation.at("when.mode", "when.mode.missing",
                    "A condition group must be either all or any"));
        }
        if (group.conditions() == null || group.conditions().isEmpty()) {
            violations.add(PolicyViolation.at("when.conditions", "when.empty",
                    "A condition group needs at least one condition"));
            return;
        }

        for (int index = 0; index < group.conditions().size(); index++) {
            String path = "when.conditions[" + index + "]";
            validateCondition(group.conditions().get(index), policy.scope(), path, violations);
        }
    }

    private void validateCondition(
            Condition condition,
            Policy.Scope scope,
            String path,
            List<PolicyViolation> violations) {

        if (condition == null) {
            violations.add(PolicyViolation.at(path, "condition.missing",
                    "A condition must not be null"));
            return;
        }

        ConditionField field = condition.field();
        Condition.Operator operator = condition.operator();

        if (field == null) {
            violations.add(PolicyViolation.at(path + ".field", "condition.field.missing",
                    "A condition needs a field"));
        }
        if (operator == null) {
            violations.add(PolicyViolation.at(path + ".operator", "condition.operator.missing",
                    "A condition needs an operator"));
        }
        if (field == null || operator == null) {
            return;
        }

        boolean operatorFitsField = validateOperatorAgainstField(field, operator, path, violations);
        validateFieldAgainstScope(field, scope, path, violations);

        // The value is only worth checking when the operator and field agree.
        // A condition that is already unusable does not need a second
        // violation describing its value.
        if (operatorFitsField) {
            validateValue(condition, field, operator, path, violations);
        }
    }

    /** @return true when the operator can be applied to this field's type */
    private boolean validateOperatorAgainstField(
            ConditionField field,
            Condition.Operator operator,
            String path,
            List<PolicyViolation> violations) {

        ConditionField.FieldType type = field.fieldType();

        if (ORDERING_OPERATORS.contains(operator)
                && type != ConditionField.FieldType.NUMBER) {
            violations.add(PolicyViolation.at(path, "condition.operator.incompatible",
                    operator + " orders its operands, so it needs a numeric field; "
                    + field.wireName() + " is " + type));
            return false;
        }

        if (LIST_OPERATORS.contains(operator)
                && type == ConditionField.FieldType.BOOLEAN) {
            violations.add(PolicyViolation.at(path, "condition.operator.incompatible",
                    operator + " over a boolean field says nothing that EQ does not; "
                    + "use EQ on " + field.wireName()));
            return false;
        }

        return true;
    }

    private void validateFieldAgainstScope(
            ConditionField field,
            Policy.Scope scope,
            String path,
            List<PolicyViolation> violations) {

        if (scope == null) {
            return;
        }

        // A pre-retrieval policy runs before any candidate exists, and a
        // post-ranking policy decides over the list as a whole, so neither can
        // answer a question about one product.
        boolean needsCandidate = field.namespace() == ConditionField.Namespace.PRODUCT
                || field.namespace() == ConditionField.Namespace.CANDIDATE;

        if (needsCandidate && scope != Policy.Scope.CANDIDATE) {
            violations.add(PolicyViolation.at(path + ".field",
                    "condition.field.scopeIncompatible",
                    field.wireName() + " describes one candidate, which a "
                    + scope + " policy does not have"));
        }
    }

    private void validateValue(
            Condition condition,
            ConditionField field,
            Condition.Operator operator,
            String path,
            List<PolicyViolation> violations) {

        Object value = condition.value();
        String valuePath = path + ".value";

        if (operator == Condition.Operator.EXISTS || operator == Condition.Operator.NOT_EXISTS) {
            if (value != null) {
                violations.add(PolicyViolation.at(valuePath, "condition.value.forbidden",
                        operator + " asks only whether the field is present, so it takes no value"));
            }
            return;
        }

        if (value == null) {
            violations.add(PolicyViolation.at(valuePath, "condition.value.required",
                    operator + " needs a value to compare against"));
            return;
        }

        if (LIST_OPERATORS.contains(operator)) {
            if (!(value instanceof Collection<?> collection)) {
                violations.add(PolicyViolation.at(valuePath, "condition.value.listRequired",
                        operator + " needs a list of values"));
                return;
            }
            if (collection.isEmpty()) {
                violations.add(PolicyViolation.at(valuePath, "condition.value.emptyList",
                        operator + " needs at least one value; an empty list matches nothing"));
                return;
            }
            for (Object element : collection) {
                if (!typeMatches(field.fieldType(), element)) {
                    violations.add(PolicyViolation.at(valuePath, "condition.value.type",
                            "every value must be " + field.fieldType() + " to compare with "
                            + field.wireName()));
                    return;
                }
            }
            return;
        }

        if (!typeMatches(field.fieldType(), value)) {
            violations.add(PolicyViolation.at(valuePath, "condition.value.type",
                    field.wireName() + " is " + field.fieldType()
                    + ", so its value cannot be " + value.getClass().getSimpleName()));
        }
    }

    private boolean typeMatches(ConditionField.FieldType type, Object value) {
        if (value == null) {
            return false;
        }
        return switch (type) {
            case STRING -> value instanceof String;
            case NUMBER -> value instanceof Number;
            case BOOLEAN -> value instanceof Boolean;
        };
    }

    // ------------------------------------------------------------------ action

    private void validateAction(Policy policy, List<PolicyViolation> violations) {
        PolicyAction action = policy.then();
        if (action == null) {
            violations.add(PolicyViolation.at("then", "then.missing",
                    "A policy needs an action"));
            return;
        }
        if (action.kind() == null) {
            violations.add(PolicyViolation.at("then.action", "then.kind.missing",
                    "An action needs a kind"));
            return;
        }

        // The three checks below are independent on purpose: an administrator
        // should see every reason the action is wrong, not the first one.
        validateActionAgainstScope(action, policy.scope(), violations);
        validateActionAgainstType(action, policy.type(), violations);
        validateActionValue(action, violations);
    }

    private void validateActionAgainstScope(
            PolicyAction action, Policy.Scope scope, List<PolicyViolation> violations) {

        if (scope == null) {
            return;
        }

        Set<PolicyAction.Kind> allowed = switch (scope) {
            case PRE_RETRIEVAL -> EnumSet.of(
                    PolicyAction.Kind.ENABLE_SOURCE, PolicyAction.Kind.DISABLE_SOURCE);
            case CANDIDATE -> EnumSet.of(
                    PolicyAction.Kind.EXCLUDE, PolicyAction.Kind.BOOST,
                    PolicyAction.Kind.PENALIZE);
            case POST_RANKING -> EnumSet.of(PolicyAction.Kind.CAP_PER_CATEGORY);
        };

        if (!allowed.contains(action.kind())) {
            violations.add(PolicyViolation.at("then", "then.scopeIncompatible",
                    action.kind() + " is not something a " + scope
                    + " policy can do; allowed here: " + allowed));
        }
    }

    private void validateActionAgainstType(
            PolicyAction action, Policy.Type type, List<PolicyViolation> violations) {

        if (type == null) {
            return;
        }

        boolean adjusts = action.kind() == PolicyAction.Kind.BOOST
                || action.kind() == PolicyAction.Kind.PENALIZE;

        if (type == Policy.Type.HARD && adjusts) {
            violations.add(PolicyViolation.at("then", "then.typeIncompatible",
                    "A HARD policy decides whether a candidate survives; "
                    + action.kind() + " only adjusts a score, so the policy should be SOFT"));
        }
        if (type == Policy.Type.SOFT && !adjusts) {
            violations.add(PolicyViolation.at("then", "then.typeIncompatible",
                    "A SOFT policy adjusts a score; " + action.kind()
                    + " is a decision, so the policy should be HARD"));
        }
    }

    /**
     * Checks what each action carries.
     *
     * Shorter than it was, because PolicyAction became a sealed interface and
     * several rules stopped being rules. "EXCLUDE takes no value" is no longer
     * enforced here: an Exclude has no field to hold one. What remains is what
     * the type system cannot express — that a magnitude falls in a range, that
     * a cap is at least one, that a source list is not empty.
     */
    private void validateActionValue(PolicyAction action, List<PolicyViolation> violations) {
        switch (action) {
            case PolicyAction.Boost boost -> magnitude(boost.magnitude(), action, violations);
            case PolicyAction.Penalize penalize ->
                    magnitude(penalize.magnitude(), action, violations);
            case PolicyAction.CapPerCategory cap -> {
                if (cap.limit() < 1) {
                    violations.add(PolicyViolation.at("then.value", "then.value.range",
                            "CAP_PER_CATEGORY needs a limit of at least 1; got "
                                    + cap.limit()));
                }
            }
            case PolicyAction.EnableSource enable -> sources(enable.sources(), violations);
            case PolicyAction.DisableSource disable -> sources(disable.sources(), violations);
            case PolicyAction.Exclude ignored -> {
                // Nothing to check: removing a candidate takes no argument.
            }
        }
    }

    private void magnitude(double value, PolicyAction action, List<PolicyViolation> violations) {
        if (!(value > MIN_MAGNITUDE_EXCLUSIVE && value <= MAX_MAGNITUDE_INCLUSIVE)) {
            // A penalty is PENALIZE with a positive magnitude. Allowing a
            // negative BOOST would give two ways to write one intent, which
            // would compare unequal and read ambiguously.
            violations.add(PolicyViolation.at("then.value", "then.value.range",
                    action.kind() + " needs a magnitude greater than 0 and at most "
                            + MAX_MAGNITUDE_INCLUSIVE + "; got " + value));
        }
    }

    private void sources(
            java.util.List<Candidate.Source> sources, List<PolicyViolation> violations) {
        if (sources.isEmpty()) {
            // A source action naming no sources changes nothing, which is
            // almost certainly not what the author meant.
            violations.add(PolicyViolation.at("then.value", "then.value.required",
                    "a source action needs at least one source"));
        }
    }
}
