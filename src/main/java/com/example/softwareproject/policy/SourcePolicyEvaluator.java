package com.example.softwareproject.policy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Resolves which candidate sources a request will use, from PRE_RETRIEVAL
 * policies.
 *
 * This is where cold start lives. orchestrator.md section 6 requires that the
 * orchestrator contain no branch testing whether a customer is new: a new
 * customer is one whose policies resolved to a smaller source set. The
 * behaviour is therefore configuration, changeable without a deployment,
 * which is the project's central claim demonstrating itself.
 *
 * Plain Java with no Spring, like the other classes in this package that
 * decide anything. Story S-19.
 */
public class SourcePolicyEvaluator {

    /**
     * Policies are applied in the same order the candidate phase uses:
     * priority, then id. Without a total order the outcome would depend on
     * the order the store happened to return rows, which changes the first
     * time someone adds an index.
     */
    private static final Comparator<Policy> EVALUATION_ORDER =
            Comparator.comparingInt(Policy::priority).thenComparing(Policy::id);

    /**
     * @param configured the sources the deployment offers
     * @param policies   PRE_RETRIEVAL policies; policies of other scopes are
     *                   ignored rather than rejected, because the caller
     *                   passes whatever is enabled and the scope is what says
     *                   where a policy applies
     */
    public SourceSelection select(Set<Candidate.Source> configured,
                                  List<Policy> policies,
                                  EvaluationContext context) {

        Set<Candidate.Source> sources = configured.isEmpty()
                ? EnumSet.noneOf(Candidate.Source.class)
                : EnumSet.copyOf(configured);
        List<SourceSelection.SourceEffect> effects = new ArrayList<>();

        List<Policy> ordered = policies.stream()
                .filter(policy -> policy.scope() == Policy.Scope.PRE_RETRIEVAL)
                .sorted(EVALUATION_ORDER)
                .toList();

        for (Policy policy : ordered) {
            // No candidate exists yet — nothing has been retrieved. A
            // condition on a candidate.* field therefore resolves to null and
            // is false, which is also what PolicyValidator refuses to let an
            // author write in this scope.
            if (!ConditionEvaluator.matches(policy.when(), null, context)) {
                continue;
            }
            switch (policy.then()) {
                case PolicyAction.EnableSource enable ->
                        apply(enable.sources(), true, policy.id(), sources, effects);
                case PolicyAction.DisableSource disable ->
                        apply(disable.sources(), false, policy.id(), sources, effects);
                default -> {
                    // Any other action is meaningless before retrieval, and
                    // PolicyValidator rejects it in this scope. Ignored here
                    // rather than thrown: a policy that slipped through
                    // should not fail every request.
                }
            }
        }

        return new SourceSelection(Set.copyOf(sources), List.copyOf(effects));
    }

    /**
     * Nothing is protected here, popularity included. Keeping a floor under a
     * request belongs to the orchestrator, which can also mark the response
     * degraded; refusing the change here would make the configuration lie
     * about what it does.
     *
     * An effect is recorded only when the set actually changed. A policy that
     * disables a source already absent did nothing, and recording it would
     * put entries in the workflow record for effects that never happened.
     */
    private static void apply(List<Candidate.Source> targets, boolean enable, String policyId,
                              Set<Candidate.Source> sources,
                              List<SourceSelection.SourceEffect> effects) {
        for (Candidate.Source source : targets) {
            boolean changed = enable ? sources.add(source) : sources.remove(source);
            if (changed) {
                effects.add(new SourceSelection.SourceEffect(policyId, source, enable));
            }
        }
    }
}
