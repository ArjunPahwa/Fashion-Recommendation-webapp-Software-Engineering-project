package com.example.softwareproject.policy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Policy validation, from the schema rows of the test table in
 * docs/design/policy-engine.md section 9, plus the structural rules in
 * sections 3.1 to 3.5.
 *
 * Written before the implementation exists.
 *
 * Violation codes rather than messages are asserted throughout: a message is
 * for a human and will be reworded, a code is a contract.
 *
 * Story S-21.
 */
class PolicyValidatorTest {

    private final PolicyValidator validator = new PolicyValidator();

    // ------------------------------------------------------------- the happy path

    @Test
    @DisplayName("A well-formed candidate-scope policy is valid")
    void wellFormedPolicyIsValid() {
        ValidationResult result = validator.validate(policy(
                "summer-dresses", Policy.Scope.CANDIDATE, Policy.Type.SOFT,
                ConditionGroup.all(
                        condition(ConditionField.PRODUCT_GROUP, Condition.Operator.EQ, "Dresses"),
                        condition(ConditionField.CONTEXT_SEASON, Condition.Operator.EQ, "SUMMER")),
                PolicyAction.boost(0.2)));

        assertTrue(result.isValid(), "unexpected violations: " + result.codes());
    }

    @Test
    @DisplayName("A hard exclusion with one condition is valid")
    void hardExclusionIsValid() {
        ValidationResult result = validator.validate(policy(
                "no-repurchase", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_PURCHASED_BY_USER, Condition.Operator.EQ, true)),
                PolicyAction.exclude()));

        assertTrue(result.isValid(), "unexpected violations: " + result.codes());
    }

    // ---------------------------------------------------------------- identity

    @Test
    @DisplayName("A blank id is rejected")
    void blankIdIsRejected() {
        ValidationResult result = validator.validate(policy(
                "  ", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                anything(), PolicyAction.exclude()));

        assertTrue(result.hasCode("id.blank"), result.codes().toString());
    }

    @Test
    @DisplayName("An id that is not a lowercase slug is rejected")
    void nonSlugIdIsRejected() {
        ValidationResult result = validator.validate(policy(
                "Summer Dresses!", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                anything(), PolicyAction.exclude()));

        assertTrue(result.hasCode("id.format"), result.codes().toString());
    }

    // --------------------------------------------------------------- structure

    @Test
    @DisplayName("A policy with no condition group is rejected")
    void missingConditionGroupIsRejected() {
        ValidationResult result = validator.validate(policy(
                "no-when", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                null, PolicyAction.exclude()));

        assertTrue(result.hasCode("when.missing"), result.codes().toString());
    }

    @Test
    @DisplayName("An empty condition list is rejected")
    void emptyConditionListIsRejected() {
        ValidationResult result = validator.validate(policy(
                "empty-when", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                new ConditionGroup(ConditionGroup.Mode.ALL, List.of()),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("when.empty"), result.codes().toString());
    }

    @Test
    @DisplayName("A missing action is rejected")
    void missingActionIsRejected() {
        ValidationResult result = validator.validate(policy(
                "no-then", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                anything(), null));

        assertTrue(result.hasCode("then.missing"), result.codes().toString());
    }

    // --------------------------------------------- operator and field agreement

    @Test
    @DisplayName("An ordering operator on a boolean field is rejected")
    void orderingOperatorOnBooleanFieldIsRejected() {
        // The spec's example: product.available GT 5 is nonsense and must not
        // be storable, even though both parts are individually well formed.
        ValidationResult result = validator.validate(policy(
                "available-gt", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_AVAILABLE, Condition.Operator.GT, 5)),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.operator.incompatible"), result.codes().toString());
    }

    @Test
    @DisplayName("An ordering operator on a string field is rejected")
    void orderingOperatorOnStringFieldIsRejected() {
        ValidationResult result = validator.validate(policy(
                "group-lt", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.LT, "Dresses")),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.operator.incompatible"), result.codes().toString());
    }

    @Test
    @DisplayName("An ordering operator on a numeric field is accepted")
    void orderingOperatorOnNumericFieldIsAccepted() {
        ValidationResult result = validator.validate(policy(
                "rank-lte", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.CANDIDATE_SOURCE_RANK, Condition.Operator.LTE, 10)),
                PolicyAction.exclude()));

        assertTrue(result.isValid(), result.codes().toString());
    }

    @Test
    @DisplayName("A value of the wrong type for its field is rejected")
    void valueOfWrongTypeIsRejected() {
        ValidationResult result = validator.validate(policy(
                "group-is-number", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.EQ, 42)),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.value.type"), result.codes().toString());
    }

    // ------------------------------------------------------------ value presence

    @Test
    @DisplayName("EXISTS must not carry a value")
    void existsWithValueIsRejected() {
        ValidationResult result = validator.validate(policy(
                "exists-with-value", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_COLOUR_GROUP, Condition.Operator.EXISTS, "Black")),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.value.forbidden"), result.codes().toString());
    }

    @Test
    @DisplayName("EXISTS with no value is accepted")
    void existsWithoutValueIsAccepted() {
        ValidationResult result = validator.validate(policy(
                "exists-colour", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_COLOUR_GROUP, Condition.Operator.EXISTS, null)),
                PolicyAction.exclude()));

        assertTrue(result.isValid(), result.codes().toString());
    }

    @Test
    @DisplayName("NOT_EXISTS must not carry a value, as EXISTS must not")
    void notExistsWithValueIsRejected() {
        ValidationResult result = validator.validate(policy(
                "not-exists-with-value", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_INDEX_GROUP, Condition.Operator.NOT_EXISTS, "Menswear")),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.value.forbidden"), result.codes().toString());
    }

    @Test
    @DisplayName("NOT_EXISTS with no value is accepted")
    void notExistsWithoutValueIsAccepted() {
        ValidationResult result = validator.validate(policy(
                "not-exists-index-group", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_INDEX_GROUP, Condition.Operator.NOT_EXISTS, null)),
                PolicyAction.exclude()));

        assertTrue(result.isValid(), result.codes().toString());
    }

    @Test
    @DisplayName("An operator other than EXISTS requires a value")
    void missingValueIsRejected() {
        ValidationResult result = validator.validate(policy(
                "eq-no-value", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.EQ, null)),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.value.required"), result.codes().toString());
    }

    @Test
    @DisplayName("IN requires a list")
    void inWithScalarValueIsRejected() {
        ValidationResult result = validator.validate(policy(
                "in-scalar", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.IN, "Dresses")),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.value.listRequired"), result.codes().toString());
    }

    @Test
    @DisplayName("IN rejects an empty list")
    void inWithEmptyListIsRejected() {
        ValidationResult result = validator.validate(policy(
                "in-empty", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.IN, List.of())),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.value.emptyList"), result.codes().toString());
    }

    @Test
    @DisplayName("IN rejects a list whose elements are of the wrong type")
    void inWithWrongElementTypeIsRejected() {
        ValidationResult result = validator.validate(policy(
                "in-mixed", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.IN,
                        List.of("Dresses", 42))),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.value.type"), result.codes().toString());
    }

    @Test
    @DisplayName("IN with a well-typed list is accepted")
    void inWithValidListIsAccepted() {
        ValidationResult result = validator.validate(policy(
                "in-valid", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.IN,
                        List.of("Dresses", "Trousers"))),
                PolicyAction.exclude()));

        assertTrue(result.isValid(), result.codes().toString());
    }

    // ------------------------------------------------------ scope and namespace

    @Test
    @DisplayName("A pre-retrieval policy may not reference product attributes")
    void preRetrievalReferencingProductIsRejected() {
        // No candidate exists when a pre-retrieval policy runs, so a condition
        // on a product attribute could never be answered.
        ValidationResult result = validator.validate(policy(
                "pre-product", Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.EQ, "Dresses")),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.field.scopeIncompatible"), result.codes().toString());
    }

    @Test
    @DisplayName("A pre-retrieval policy may not reference a product's index group")
    void preRetrievalReferencingIndexGroupIsRejected() {
        ValidationResult result = validator.validate(policy(
                "pre-index-group", Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_INDEX_GROUP, Condition.Operator.EQ, "Menswear")),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.field.scopeIncompatible"), result.codes().toString());
    }

    @Test
    @DisplayName("Age is a number: comparing it with text is rejected")
    void ageComparedWithTextIsRejected() {
        ValidationResult result = validator.validate(policy(
                "age-text", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.USER_AGE, Condition.Operator.LT, "thirty")),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.value.type"), result.codes().toString());
    }

    @Test
    @DisplayName("A pre-retrieval policy may not reference candidate attributes")
    void preRetrievalReferencingCandidateIsRejected() {
        ValidationResult result = validator.validate(policy(
                "pre-candidate", Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.CANDIDATE_SOURCE_RANK, Condition.Operator.LTE, 5)),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.field.scopeIncompatible"), result.codes().toString());
    }

    @Test
    @DisplayName("A post-ranking policy may not reference product attributes")
    void postRankingReferencingProductIsRejected() {
        ValidationResult result = validator.validate(policy(
                "post-product", Policy.Scope.POST_RANKING, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.EQ, "Dresses")),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("condition.field.scopeIncompatible"), result.codes().toString());
    }

    // ----------------------------------------------------- scope and action

    @Test
    @DisplayName("A candidate-scope policy may not disable a source")
    void candidateScopeWithSourceActionIsRejected() {
        ValidationResult result = validator.validate(policy(
                "candidate-disables-source", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                anything(),
                PolicyAction.disableSource(List.of(Candidate.Source.VISUAL))));

        assertTrue(result.hasCode("then.scopeIncompatible"), result.codes().toString());
    }

    @Test
    @DisplayName("A pre-retrieval policy may not exclude a candidate")
    void preRetrievalWithExcludeIsRejected() {
        ValidationResult result = validator.validate(policy(
                "pre-excludes", Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.USER_INTERACTION_COUNT, Condition.Operator.EQ, 0)),
                PolicyAction.exclude()));

        assertTrue(result.hasCode("then.scopeIncompatible"), result.codes().toString());
    }

    // ------------------------------------------------------- type and action

    @Test
    @DisplayName("A hard policy may not boost")
    void hardPolicyWithBoostIsRejected() {
        ValidationResult result = validator.validate(policy(
                "hard-boost", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                anything(), PolicyAction.boost(0.2)));

        assertTrue(result.hasCode("then.typeIncompatible"), result.codes().toString());
    }

    @Test
    @DisplayName("A soft policy may not exclude")
    void softPolicyWithExcludeIsRejected() {
        ValidationResult result = validator.validate(policy(
                "soft-exclude", Policy.Scope.CANDIDATE, Policy.Type.SOFT,
                anything(), PolicyAction.exclude()));

        assertTrue(result.hasCode("then.typeIncompatible"), result.codes().toString());
    }

    // ------------------------------------------------------------ action values

    @Test
    @DisplayName("A negative boost magnitude is rejected")
    void negativeBoostIsRejected() {
        // A penalty is expressed as PENALIZE with a positive magnitude. Two
        // ways to say one thing would let the same intent be written twice
        // and compared unequal.
        ValidationResult result = validator.validate(policy(
                "negative-boost", Policy.Scope.CANDIDATE, Policy.Type.SOFT,
                anything(), PolicyAction.boost(-0.2)));

        assertTrue(result.hasCode("then.value.range"), result.codes().toString());
    }

    @Test
    @DisplayName("A zero boost magnitude is rejected")
    void zeroBoostIsRejected() {
        ValidationResult result = validator.validate(policy(
                "zero-boost", Policy.Scope.CANDIDATE, Policy.Type.SOFT,
                anything(), PolicyAction.boost(0.0)));

        assertTrue(result.hasCode("then.value.range"), result.codes().toString());
    }

    @Test
    @DisplayName("A boost magnitude above one is rejected")
    void oversizedBoostIsRejected() {
        ValidationResult result = validator.validate(policy(
                "huge-boost", Policy.Scope.CANDIDATE, Policy.Type.SOFT,
                anything(), PolicyAction.boost(1.5)));

        assertTrue(result.hasCode("then.value.range"), result.codes().toString());
    }

    @Test
    @DisplayName("A boost magnitude of exactly one is accepted")
    void boostOfExactlyOneIsAccepted() {
        ValidationResult result = validator.validate(policy(
                "max-boost", Policy.Scope.CANDIDATE, Policy.Type.SOFT,
                anything(), PolicyAction.boost(1.0)));

        assertTrue(result.isValid(), result.codes().toString());
    }

    @Test
    @DisplayName("A negative penalty magnitude is rejected")
    void negativePenaltyIsRejected() {
        ValidationResult result = validator.validate(policy(
                "negative-penalty", Policy.Scope.CANDIDATE, Policy.Type.SOFT,
                anything(), PolicyAction.penalize(-0.3)));

        assertTrue(result.hasCode("then.value.range"), result.codes().toString());
    }

    // "EXCLUDE must not carry a value" was a test here until PolicyAction
    // became a sealed interface. PolicyAction.Exclude has no field to hold a
    // value, so the rule is no longer something the validator can be asked to
    // enforce — it is a state that cannot be constructed. The check survives
    // where it is still reachable, in PolicyDefinitionCodecTest, because JSON
    // can still offer one.

    @Test
    @DisplayName("A source action naming no sources is rejected")
    void emptySourceListIsRejected() {
        // An action that changes nothing. Almost certainly a mistake, and
        // silently doing nothing is the failure mode this project keeps
        // refusing to accept.
        ValidationResult result = validator.validate(policy(
                "disables-nothing", Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.USER_INTERACTION_COUNT, Condition.Operator.EQ, 0)),
                PolicyAction.disableSource(List.of())));

        assertTrue(result.hasCode("then.value.required"), result.codes().toString());
    }

    @Test
    @DisplayName("A category cap below one is rejected")
    void capBelowOneIsRejected() {
        ValidationResult result = validator.validate(policy(
                "cap-zero", Policy.Scope.POST_RANKING, Policy.Type.HARD,
                anything(), PolicyAction.capPerCategory(0)));

        assertTrue(result.hasCode("then.value.range"), result.codes().toString());
    }

    @Test
    @DisplayName("A pre-retrieval policy disabling sources is valid")
    void preRetrievalSourceActionIsValid() {
        // The cold-start mechanism orchestrator.md section 6 describes: a new
        // customer is a customer whose policies resolved to a smaller source
        // set, with no branch anywhere in the orchestrator.
        ValidationResult result = validator.validate(policy(
                "cold-start", Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.USER_INTERACTION_COUNT, Condition.Operator.EQ, 0)),
                PolicyAction.disableSource(List.of(
                        Candidate.Source.VISUAL, Candidate.Source.BPR))));

        assertTrue(result.isValid(), result.codes().toString());
    }

    // -------------------------------------------------- reporting and behaviour

    @Test
    @DisplayName("Every violation is reported, not only the first")
    void allViolationsAreReported() {
        ValidationResult result = validator.validate(policy(
                "Bad Id!", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_AVAILABLE, Condition.Operator.GT, 5)),
                PolicyAction.boost(-1.0)));

        assertTrue(result.violations().size() >= 3,
                "expected id, operator and action violations together, got " + result.codes());
        assertTrue(result.hasCode("id.format"));
        assertTrue(result.hasCode("condition.operator.incompatible"));
        assertFalse(result.isValid());
    }

    @Test
    @DisplayName("Every violation names the part of the policy it came from")
    void violationsCarryAPath() {
        ValidationResult result = validator.validate(policy(
                "bad-condition", Policy.Scope.CANDIDATE, Policy.Type.HARD,
                ConditionGroup.all(condition(
                        ConditionField.PRODUCT_AVAILABLE, Condition.Operator.GT, 5)),
                PolicyAction.exclude()));

        assertTrue(result.violations().stream()
                        .allMatch(violation -> violation.path() != null
                                && !violation.path().isBlank()),
                "every violation needs a path an administrator can act on");
    }

    @Test
    @DisplayName("A disabled policy is validated just as strictly as an enabled one")
    void disabledPolicyIsStillValidated() {
        // Validation happens on write. A policy stored broken but disabled
        // would fail the moment someone enabled it, which is the worst time
        // to discover it.
        Policy broken = new Policy(
                "broken-but-off", "broken", Policy.Scope.CANDIDATE, Policy.Type.SOFT,
                10, false, anything(), PolicyAction.exclude());

        assertFalse(validator.validate(broken).isValid());
    }

    // --------------------------------------------------------------- helpers

    private static Policy policy(String id, Policy.Scope scope, Policy.Type type,
                                 ConditionGroup when, PolicyAction then) {
        return new Policy(id, "test policy", scope, type, 10, true, when, then);
    }

    private static Condition condition(
            ConditionField field, Condition.Operator operator, Object value) {
        return new Condition(field, operator, value);
    }

    private static ConditionGroup anything() {
        return ConditionGroup.all(new Condition(
                ConditionField.PRODUCT_AVAILABLE, Condition.Operator.EQ, true));
    }
}
