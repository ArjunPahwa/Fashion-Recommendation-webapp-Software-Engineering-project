package com.example.softwareproject.policy;

import java.util.List;

/**
 * Builders for policy tests. Keeps the tests readable so that what is being
 * asserted stays visible, rather than being buried in construction.
 */
final class PolicyFixtures {

    static final EvaluationContext SUMMER_HOMEPAGE = new EvaluationContext(
            new EvaluationContext.User(25, 10, "Jersey Basic", false),
            new EvaluationContext.Request(
                    EvaluationContext.Season.SUMMER,
                    EvaluationContext.RequestType.HOMEPAGE));

    private PolicyFixtures() {
    }

    static Policy hard(String id, int priority, ConditionGroup when) {
        return new Policy(id, id, Policy.Scope.CANDIDATE, Policy.Type.HARD,
                priority, true, when, PolicyAction.exclude());
    }

    static Policy boost(String id, int priority, double magnitude, ConditionGroup when) {
        return new Policy(id, id, Policy.Scope.CANDIDATE, Policy.Type.SOFT,
                priority, true, when, PolicyAction.boost(magnitude));
    }

    static Policy penalize(String id, int priority, double magnitude, ConditionGroup when) {
        return new Policy(id, id, Policy.Scope.CANDIDATE, Policy.Type.SOFT,
                priority, true, when, PolicyAction.penalize(magnitude));
    }

    static Policy disabled(Policy policy) {
        return new Policy(policy.id(), policy.name(), policy.scope(), policy.type(),
                policy.priority(), false, policy.when(), policy.then());
    }

    /** A condition that matches every candidate used in these tests. */
    static ConditionGroup matchesAnything() {
        return ConditionGroup.all(
                new Condition(ConditionField.PRODUCT_AVAILABLE, Condition.Operator.EQ, true));
    }

    static ConditionGroup groupIs(String productGroup) {
        return ConditionGroup.all(
                new Condition(ConditionField.PRODUCT_GROUP, Condition.Operator.EQ, productGroup));
    }

    static ConditionGroup colourIs(String colour) {
        return ConditionGroup.all(
                new Condition(ConditionField.PRODUCT_COLOUR_GROUP, Condition.Operator.EQ, colour));
    }

    static Candidate candidate(String productId, double baseScore) {
        return candidate(productId, baseScore, "Dresses", "Black");
    }

    static Candidate candidate(String productId, double baseScore,
                               String productGroup, String colourGroup) {
        return new Candidate(
                productId,
                new Candidate.Product("Dress", productGroup, colourGroup,
                        "Womenswear", true, false, false),
                List.of(new Candidate.SourceHit(Candidate.Source.VISUAL, 1, 0.9)),
                baseScore);
    }

    /** A candidate whose colour_group is null, for the null-handling rules. */
    static Candidate candidateWithNullColour(String productId, double baseScore) {
        return new Candidate(
                productId,
                new Candidate.Product("Dress", "Dresses", null,
                        "Womenswear", true, false, false),
                List.of(new Candidate.SourceHit(Candidate.Source.VISUAL, 1, 0.9)),
                baseScore);
    }

    static Candidate purchasedCandidate(String productId, double baseScore) {
        return new Candidate(
                productId,
                new Candidate.Product("Dress", "Dresses", "Black",
                        "Womenswear", true, true, false),
                List.of(new Candidate.SourceHit(Candidate.Source.VISUAL, 1, 0.9)),
                baseScore);
    }
}
