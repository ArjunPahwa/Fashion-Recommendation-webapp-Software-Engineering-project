package com.example.softwareproject.policy;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Resolves a condition against a candidate and its context.
 *
 * Two invariants hold for every path through this class:
 *
 * 1. It never throws. A condition on a missing, null or type-incompatible
 *    attribute evaluates false. The H&M product metadata has gaps, so this
 *    path is exercised in normal operation, and an exception here would fail
 *    a recommendation request rather than merely skip a rule.
 *
 * 2. It never executes anything from the policy. Fields come from a closed
 *    enum, operators from a sealed set, and values are compared, never
 *    interpreted. A policy is data read by fixed code.
 */
final class ConditionEvaluator {

    private ConditionEvaluator() {
    }

    static boolean matches(ConditionGroup group, Candidate candidate, EvaluationContext context) {
        if (group == null || group.conditions().isEmpty()) {
            // An empty group matches nothing rather than everything: a rule
            // with no conditions is almost certainly a mistake, and the safer
            // reading of a mistake is "has no effect".
            return false;
        }
        return switch (group.mode()) {
            case ALL -> group.conditions().stream()
                    .allMatch(condition -> matches(condition, candidate, context));
            case ANY -> group.conditions().stream()
                    .anyMatch(condition -> matches(condition, candidate, context));
        };
    }

    static boolean matches(Condition condition, Candidate candidate, EvaluationContext context) {
        // candidate.source resolves to a set of sources rather than one value,
        // so it has its own rules: EQ and IN are true if ANY source matches,
        // and NEQ and NOT_IN are true only if NO source matches.
        if (condition.field() == ConditionField.CANDIDATE_SOURCE) {
            return matchesSource(condition, candidate);
        }

        Object actual = resolve(condition.field(), candidate, context);

        if (condition.operator() == Condition.Operator.EXISTS) {
            return actual != null;
        }
        if (condition.operator() == Condition.Operator.NOT_EXISTS) {
            return actual == null;
        }
        if (actual == null) {
            return false;
        }

        return switch (condition.operator()) {
            case EQ -> equalValues(actual, condition.value());
            case NEQ -> !equalValues(actual, condition.value());
            case IN -> asCollection(condition.value()).stream()
                    .anyMatch(expected -> equalValues(actual, expected));
            case NOT_IN -> asCollection(condition.value()).stream()
                    .noneMatch(expected -> equalValues(actual, expected));
            case GT -> compareNumbers(actual, condition.value(), result -> result > 0);
            case GTE -> compareNumbers(actual, condition.value(), result -> result >= 0);
            case LT -> compareNumbers(actual, condition.value(), result -> result < 0);
            case LTE -> compareNumbers(actual, condition.value(), result -> result <= 0);
            case EXISTS -> true;
            case NOT_EXISTS -> false;
        };
    }

    private static boolean matchesSource(Condition condition, Candidate candidate) {
        if (candidate == null) {
            // No candidate to have provenance: evaluated before retrieval.
            return false;
        }
        List<Candidate.Source> sources = candidate.provenance().stream()
                .map(Candidate.SourceHit::source)
                .toList();

        return switch (condition.operator()) {
            case EQ -> sources.stream().anyMatch(s -> equalValues(s.name(), condition.value()));
            case NEQ -> sources.stream().noneMatch(s -> equalValues(s.name(), condition.value()));
            case IN -> sources.stream().anyMatch(s -> asCollection(condition.value()).stream()
                    .anyMatch(expected -> equalValues(s.name(), expected)));
            case NOT_IN -> sources.stream().noneMatch(s -> asCollection(condition.value()).stream()
                    .anyMatch(expected -> equalValues(s.name(), expected)));
            case EXISTS -> !sources.isEmpty();
            case NOT_EXISTS -> sources.isEmpty();
            default -> false;
        };
    }

    private static Object resolve(
            ConditionField field, Candidate candidate, EvaluationContext context) {

        // Null-safe on the candidate as well as the context. A PRE_RETRIEVAL
        // policy is evaluated before anything has been retrieved, so there is
        // no candidate at all, and this class's contract is that it never
        // throws. A product field then resolves to null and its condition is
        // false, which is the same answer an absent attribute gives.
        Candidate.Product product = candidate == null ? null : candidate.product();
        EvaluationContext.User user = context == null ? null : context.user();
        EvaluationContext.Request request = context == null ? null : context.request();

        return switch (field) {
            case USER_INTERACTION_COUNT -> user == null ? null : user.interactionCount();
            case USER_DAYS_SINCE_LAST_PURCHASE -> user == null ? null : user.daysSinceLastPurchase();
            case USER_TOP_PRODUCT_GROUP -> user == null ? null : user.topProductGroup();
            case USER_IS_NEW -> user == null ? null : user.isNew();
            case USER_PREFERRED_COLOUR -> user == null ? null : user.preferredColour();
            case USER_PREFERRED_PRODUCT_GROUP ->
                    user == null ? null : user.preferredProductGroup();

            // Enums are compared by name so a policy's JSON carries a string
            // rather than an ordinal, which would break the moment the enum
            // gained a constant.
            case CONTEXT_SEASON -> request == null || request.season() == null
                    ? null : request.season().name();
            case CONTEXT_REQUEST_TYPE -> request == null || request.requestType() == null
                    ? null : request.requestType().name();

            case USER_SHOPPING_FOR -> user == null ? null : user.shoppingFor();
            case USER_AGE -> user == null ? null : user.age();
            case PRODUCT_INDEX_GROUP -> product == null ? null : product.indexGroup();
            case PRODUCT_TYPE -> product == null ? null : product.productType();
            case PRODUCT_GROUP -> product == null ? null : product.productGroup();
            case PRODUCT_COLOUR_GROUP -> product == null ? null : product.colourGroup();
            case PRODUCT_DEPARTMENT -> product == null ? null : product.department();
            case PRODUCT_AVAILABLE -> product == null ? null : product.available();
            case PRODUCT_PURCHASED_BY_USER -> product == null ? null : product.purchasedByUser();
            case PRODUCT_IN_WISHLIST -> product == null ? null : product.inWishlist();

            case CANDIDATE_SOURCE_RANK ->
                    candidate == null || candidate.provenance().isEmpty()
                            ? null : candidate.bestRank();
            case CANDIDATE_SOURCE_SCORE -> bestRankedScore(candidate);

            // Handled before resolution; listed so the switch stays exhaustive
            // and adding a field to the registry is a compile error here.
            case CANDIDATE_SOURCE -> null;
        };
    }

    private static Double bestRankedScore(Candidate candidate) {
        if (candidate == null) {
            return null;
        }
        return candidate.provenance().stream()
                .min((left, right) -> Integer.compare(left.rank(), right.rank()))
                .map(Candidate.SourceHit::rawScore)
                .orElse(null);
    }

    private static boolean equalValues(Object actual, Object expected) {
        if (actual == null || expected == null) {
            return false;
        }
        if (actual instanceof Number actualNumber && expected instanceof Number expectedNumber) {
            return Double.compare(actualNumber.doubleValue(), expectedNumber.doubleValue()) == 0;
        }
        return Objects.equals(actual, expected);
    }

    private static boolean compareNumbers(
            Object actual, Object expected, java.util.function.IntPredicate accept) {

        if (actual instanceof Number actualNumber && expected instanceof Number expectedNumber) {
            return accept.test(Double.compare(
                    actualNumber.doubleValue(), expectedNumber.doubleValue()));
        }
        // An ordering comparison on a non-numeric field is a configuration
        // error that PolicyValidator rejects on write. If one reaches here, it
        // has no effect rather than breaking the request.
        return false;
    }

    private static Collection<?> asCollection(Object value) {
        return value instanceof Collection<?> collection ? collection : List.of();
    }
}
