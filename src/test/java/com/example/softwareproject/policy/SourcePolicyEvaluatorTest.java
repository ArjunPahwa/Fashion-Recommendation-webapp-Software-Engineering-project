package com.example.softwareproject.policy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PRE_RETRIEVAL policies deciding which candidate sources run.
 *
 * This is the cold-start mechanism orchestrator.md section 6 specifies, and
 * the claim it rests on: there is no branch anywhere testing whether a
 * customer is new. A new customer is a customer whose policies resolved to a
 * smaller source set.
 *
 * Story S-19.
 */
class SourcePolicyEvaluatorTest {

    private static final Set<Candidate.Source> ALL = EnumSet.of(
            Candidate.Source.POPULARITY, Candidate.Source.VISUAL, Candidate.Source.BPR);

    private final SourcePolicyEvaluator evaluator = new SourcePolicyEvaluator();

    @Test
    @DisplayName("With no policies the configured set is used unchanged")
    void noPoliciesChangeNothing() {
        SourceSelection selection = evaluator.select(ALL, List.of(), established());

        assertEquals(ALL, selection.sources());
        assertTrue(selection.effects().isEmpty());
    }

    @Test
    @DisplayName("A matching policy removes a source and the removal is attributed")
    void disableRemovesASource() {
        SourceSelection selection = evaluator.select(ALL,
                List.of(disableFor("no-bpr", 10, Condition.Operator.LT, 3,
                        Candidate.Source.BPR)),
                newCustomer());

        assertEquals(EnumSet.of(Candidate.Source.POPULARITY, Candidate.Source.VISUAL),
                selection.sources());
        assertEquals(1, selection.effects().size());
        assertEquals("no-bpr", selection.effects().get(0).policyId());
        assertEquals(Candidate.Source.BPR, selection.effects().get(0).source());
        assertEquals(false, selection.effects().get(0).enabled());
    }

    @Test
    @DisplayName("A policy whose condition does not match changes nothing")
    void nonMatchingPolicyIsInert() {
        SourceSelection selection = evaluator.select(ALL,
                List.of(disableFor("no-bpr", 10, Condition.Operator.LT, 3,
                        Candidate.Source.BPR)),
                established());

        assertEquals(ALL, selection.sources());
        assertTrue(selection.effects().isEmpty());
    }

    @Test
    @DisplayName("Cold start removes both sources that need history")
    void coldStartLeavesPopularityOnly() {
        // The whole point. A brand-new account keeps popularity and loses the
        // two sources that have nothing to work with, by configuration.
        Policy policy = new Policy("cold-start", "No history yet",
                Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD, 10, true,
                ConditionGroup.all(new Condition(ConditionField.USER_INTERACTION_COUNT,
                        Condition.Operator.EQ, 0)),
                PolicyAction.disableSource(List.of(
                        Candidate.Source.VISUAL, Candidate.Source.BPR)));

        SourceSelection selection = evaluator.select(ALL, List.of(policy), newCustomer());

        assertEquals(EnumSet.of(Candidate.Source.POPULARITY), selection.sources());
        assertEquals(2, selection.effects().size());
    }

    @Test
    @DisplayName("A policy can enable a source the configuration left out")
    void enableAddsASource() {
        SourceSelection selection = evaluator.select(
                EnumSet.of(Candidate.Source.POPULARITY),
                List.of(new Policy("add-visual", "Visual for established customers",
                        Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD, 10, true,
                        ConditionGroup.all(new Condition(
                                ConditionField.USER_INTERACTION_COUNT,
                                Condition.Operator.GTE, 3)),
                        PolicyAction.enableSource(List.of(Candidate.Source.VISUAL)))),
                established());

        assertEquals(EnumSet.of(Candidate.Source.POPULARITY, Candidate.Source.VISUAL),
                selection.sources());
    }

    @Test
    @DisplayName("Later policies win, and order is priority then id")
    void evaluationOrderDecidesTheOutcome() {
        // Same ordering rule as the candidate evaluator. Without it the
        // outcome would depend on the order the store happened to return
        // rows, which is the kind of thing that changes under a new index.
        Policy disables = disableFor("a-disables", 10, Condition.Operator.GTE, 0,
                Candidate.Source.VISUAL);
        Policy enables = new Policy("b-enables", "Put it back",
                Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD, 20, true,
                ConditionGroup.all(new Condition(ConditionField.USER_INTERACTION_COUNT,
                        Condition.Operator.GTE, 0)),
                PolicyAction.enableSource(List.of(Candidate.Source.VISUAL)));

        assertTrue(evaluator.select(ALL, List.of(enables, disables), established())
                .sources().contains(Candidate.Source.VISUAL),
                "the higher-priority enable should be applied last and win");
        assertTrue(evaluator.select(ALL, List.of(disables, enables), established())
                .sources().contains(Candidate.Source.VISUAL),
                "the result must not depend on the order the policies arrived in");
    }

    @Test
    @DisplayName("Policies of other scopes are ignored")
    void onlyPreRetrievalPoliciesApply() {
        Policy candidateScope = new Policy("not-mine", "Candidate scope",
                Policy.Scope.CANDIDATE, Policy.Type.SOFT, 10, true,
                ConditionGroup.all(new Condition(ConditionField.USER_INTERACTION_COUNT,
                        Condition.Operator.GTE, 0)),
                PolicyAction.boost(0.2));

        assertEquals(ALL, evaluator.select(ALL, List.of(candidateScope), established()).sources());
    }

    @Test
    @DisplayName("Disabling every source is allowed, and leaves nothing")
    void everySourceCanBeDisabled() {
        // The evaluator does not protect popularity. Keeping a floor under a
        // request is the orchestrator's job, where it can also say the
        // response was degraded; silently ignoring a policy here would make
        // the configuration lie about what it does.
        Policy policy = new Policy("all-off", "Everything off",
                Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD, 10, true,
                ConditionGroup.all(new Condition(ConditionField.USER_INTERACTION_COUNT,
                        Condition.Operator.GTE, 0)),
                PolicyAction.disableSource(List.of(Candidate.Source.POPULARITY,
                        Candidate.Source.VISUAL, Candidate.Source.BPR)));

        assertTrue(evaluator.select(ALL, List.of(policy), established()).sources().isEmpty());
    }

    // ---------------------------------------------------------------- helpers

    private static Policy disableFor(String id, int priority,
                                     Condition.Operator operator, Object value,
                                     Candidate.Source source) {
        return new Policy(id, id, Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD,
                priority, true,
                ConditionGroup.all(new Condition(
                        ConditionField.USER_INTERACTION_COUNT, operator, value)),
                PolicyAction.disableSource(List.of(source)));
    }

    private static EvaluationContext newCustomer() {
        return context(0);
    }

    private static EvaluationContext established() {
        return context(25);
    }

    private static EvaluationContext context(int interactionCount) {
        return new EvaluationContext(
                new EvaluationContext.User(interactionCount, 10, "Jersey Basic",
                        interactionCount == 0),
                new EvaluationContext.Request(
                        EvaluationContext.Season.SUMMER,
                        EvaluationContext.RequestType.HOMEPAGE));
    }
}
