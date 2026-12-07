package com.example.softwareproject.policy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads and writes policies, and is the only place that decides what to do
 * with a stored policy that cannot be used.
 *
 * Both validation stages run on write and again on load. Validating on load
 * looks redundant, but a definition can go bad after it was written: by a hand
 * edit against the database, by a restore from an older dump, or by a field
 * being removed from the registry in a later release. The engine must not be
 * handed a policy it cannot evaluate.
 *
 * A policy that fails either stage is skipped and reported, never partially
 * applied, and never allowed to fail the whole load. One bad row would
 * otherwise take down every recommendation.
 *
 * Known gap, recorded rather than hidden: the optimistic locking on
 * PolicyEntity protects the entity edit path, which is what
 * PolicyPersistenceIntegrationTest exercises, but `save` below re-reads the
 * row before writing, so two concurrent calls to `save` would not collide —
 * the later one wins silently. Closing that needs the caller to supply the
 * version it edited, which belongs with the administration API (S-24) where
 * there is a request to carry it. No untested code has been added here for it.
 *
 * Part of stories S-21 and S-25.
 */
@Service
public class PolicyStore {

    private static final Logger log = LoggerFactory.getLogger(PolicyStore.class);

    private final PolicyRepository repository;

    /**
     * The codec and the validator are constructed here rather than injected.
     * Both are stateless pure logic with no configuration and no dependencies,
     * and neither carries a Spring annotation, which keeps the engine
     * unit-testable without an application context per CLAUDE.md section 2 —
     * PolicyValidatorTest and PolicyDefinitionCodecTest both just call `new`.
     * If either gains configuration — ADJUSTMENT_CAP and the default category
     * cap are still open in policy-engine.md section 10 — it becomes a bean
     * then, when there is something to configure.
     */
    private final PolicyDefinitionCodec codec = new PolicyDefinitionCodec();
    private final PolicyValidator validator = new PolicyValidator();

    PolicyStore(PolicyRepository repository) {
        this.repository = repository;
    }

    /**
     * Validates and stores a policy. Nothing is written unless the policy is
     * valid, so a rejected policy leaves no row behind.
     */
    @Transactional
    public ValidationResult save(Policy policy) {
        ValidationResult result = validator.validate(policy);
        if (!result.isValid()) {
            return result;
        }

        String definition = codec.write(new PolicyDefinition(policy.when(), policy.then()));

        PolicyEntity entity = repository.findById(policy.id()).orElse(null);
        if (entity == null) {
            entity = new PolicyEntity(
                    policy.id(), policy.name(), policy.scope(), policy.type(),
                    policy.priority(), policy.enabled(), definition);
        } else {
            entity.setName(policy.name());
            entity.setPriority(policy.priority());
            entity.setEnabled(policy.enabled());
            entity.setDefinition(definition);
        }
        repository.save(entity);

        return result;
    }

    /**
     * Every enabled policy that can be read and is legal, plus the ones that
     * were skipped and why. A policy is never partially applied.
     */
    @Transactional(readOnly = true)
    public LoadResult loadEnabled() {
        List<Policy> usable = new ArrayList<>();
        List<SkippedPolicy> skipped = new ArrayList<>();

        for (PolicyEntity entity : repository.findByEnabledTrue()) {
            PolicyDefinitionCodec.ParseResult parsed = codec.read(entity.getDefinition());
            if (!parsed.ok() || parsed.definition() == null) {
                skip(skipped, entity.getId(), parsed.violations(), "could not be read");
                continue;
            }

            Policy policy = new Policy(
                    entity.getId(), entity.getName(), entity.getScope(), entity.getType(),
                    entity.getPriority(), entity.isEnabled(),
                    parsed.definition().when(), parsed.definition().then());

            ValidationResult validated = validator.validate(policy);
            if (!validated.isValid()) {
                skip(skipped, entity.getId(), validated.violations(), "is not valid");
                continue;
            }

            usable.add(policy);
        }

        return new LoadResult(List.copyOf(usable), List.copyOf(skipped));
    }

    private void skip(List<SkippedPolicy> skipped, String policyId,
                      List<PolicyViolation> violations, String reason) {
        // Error level: a stored policy that cannot be used is a configuration
        // fault someone has to fix, not a routine event.
        log.error("Skipping policy {}: it {}. Violations: {}", policyId, reason,
                violations.stream().map(PolicyViolation::code).toList());
        skipped.add(new SkippedPolicy(policyId, violations));
    }

    /** The outcome of a load: what is usable, and what was set aside. */
    public record LoadResult(List<Policy> policies, List<SkippedPolicy> skipped) {
    }

    /** A stored policy that could not be used, kept so it can be reported. */
    public record SkippedPolicy(String policyId, List<PolicyViolation> violations) {
    }
}
