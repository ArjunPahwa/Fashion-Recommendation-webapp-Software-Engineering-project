package com.example.softwareproject.policy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The post-ranking phase: policy-engine.md section 4.5.
 *
 * Runs once over the ranked list, after every candidate has its final score,
 * and decides which of them are returned. The only action in this scope is
 * CAP_PER_CATEGORY, a diversity rule: at most N products from any one product
 * group, so that a request does not come back as twenty near-identical pairs
 * of jeans because jeans happen to rank well.
 *
 * Deliberately free of Spring: the deciding class has to be testable without
 * an application context, per CLAUDE.md section 2.
 */
public final class PostRankingEvaluator {

    /**
     * Applies the cap, if one is enabled and matches, and returns the products
     * to recommend together with every effect that produced them.
     *
     * @param ranked  candidates in final ranked order
     * @param policies enabled policies; those out of scope are ignored here
     * @param limit   how many products the caller asked for
     */
    public PostRankingEvaluation select(
            List<Candidate> ranked, List<Policy> policies,
            EvaluationContext context, int limit) {

        // Scope first, then action. Reading the action alone would let a
        // policy filed under the wrong scope fire in a phase it was never
        // validated for -- the registry restricts which fields a POST_RANKING
        // condition may name, and that restriction only means anything if the
        // scope is what decides when the policy runs.
        List<Policy> caps = policies.stream()
                .filter(policy -> policy.scope() == Policy.Scope.POST_RANKING)
                .filter(policy -> policy.then() instanceof PolicyAction.CapPerCategory)
                .filter(policy -> ConditionEvaluator.matches(policy.when(), null, context))
                .sorted(Policy.EVALUATION_ORDER)
                .toList();

        if (caps.isEmpty()) {
            return new PostRankingEvaluation(productIds(ranked, limit), List.of(), List.of());
        }

        Policy applied = caps.getFirst();
        int cap = ((PolicyAction.CapPerCategory) applied.then()).limit();

        // More than one cap is a configuration mistake, not a crash. One wins
        // deterministically and the others are reported, so an administrator
        // can see why their rule did nothing rather than wonder.
        List<PostRankingEvaluation.CapOverride> overrides = caps.stream()
                .skip(1)
                .map(policy -> new PostRankingEvaluation.CapOverride(
                        policy.id(), ((PolicyAction.CapPerCategory) policy.then()).limit()))
                .toList();

        List<String> admitted = new ArrayList<>();
        List<Candidate> passedOver = new ArrayList<>();
        List<PolicyApplication> applications = new ArrayList<>();
        Map<String, Integer> perGroup = new HashMap<>();

        for (Candidate candidate : ranked) {
            if (admitted.size() == limit) {
                break;
            }
            // A product with no group forms its own bucket rather than
            // throwing. Source metadata has gaps, and a gap must not decide
            // what a customer sees.
            String group = candidate.product() == null ? null : candidate.product().productGroup();
            int seen = perGroup.getOrDefault(group, 0);

            if (seen < cap) {
                admitted.add(candidate.productId());
                perGroup.put(group, seen + 1);
            } else {
                passedOver.add(candidate);
                // Recorded even for candidates that reappear below. A product
                // the cap moved down has been affected by a policy, and
                // whoever asks why it is third rather than first needs this
                // row to answer the question.
                applications.add(new PolicyApplication(
                        candidate.productId(), applied.id(),
                        PolicyApplication.Effect.CAPPED, null));
            }
        }

        // Section 4.5: passed-over candidates are appended rather than
        // dropped, so a strict cap cannot return fewer recommendations than
        // exist. A cap of one over a single-group catalogue would otherwise
        // answer a request for twenty products with one.
        for (Candidate candidate : passedOver) {
            if (admitted.size() == limit) {
                break;
            }
            admitted.add(candidate.productId());
        }

        return new PostRankingEvaluation(
                List.copyOf(admitted), List.copyOf(applications), overrides);
    }

    private static List<String> productIds(List<Candidate> ranked, int limit) {
        return ranked.stream().limit(limit).map(Candidate::productId).toList();
    }
}
