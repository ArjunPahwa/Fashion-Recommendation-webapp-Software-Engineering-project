package com.example.softwareproject.policy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Sort;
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
 * Two write paths, on purpose. `save` is an unconditional upsert used by
 * seeding and by tests; `create` and `update` are the administration API's
 * paths and are the only ones that enforce identity and version. `update`
 * requires the version the administrator was editing, which closes the gap
 * `save` has: `save` re-reads the row before writing, so two concurrent calls
 * to it cannot collide and the later one wins silently.
 *
 * The version is checked explicitly as well as by @Version on the entity. The
 * explicit check gives a definite 409 rather than depending on the subtleties
 * of a detached-entity merge; @Version remains the real guard, because the
 * read and the write are not one atomic step.
 *
 * Part of stories S-21, S-24 and S-25.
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

    // ------------------------------------------- the administration API's paths

    /**
     * Stores a policy that does not exist yet.
     *
     * The definition is validated before the id is checked: if both are wrong,
     * the definition's violations are the more actionable answer.
     */
    @Transactional
    public SaveOutcome create(PolicyCommand command) {
        Checked checked = check(command);
        if (!checked.ok()) {
            return new SaveOutcome(checked.violations(), null);
        }
        if (repository.existsById(command.id())) {
            throw new DuplicatePolicyException(command.id());
        }

        PolicyEntity entity = new PolicyEntity(
                command.id(), command.name(), command.scope(), command.type(),
                command.priority(), command.enabled(), codec.write(checked.definition()));
        repository.saveAndFlush(entity);

        return new SaveOutcome(List.of(), describe(entity, List.of()));
    }

    /**
     * Applies an edit to an existing policy.
     *
     * @throws PolicyNotFoundException          if there is no such policy
     * @throws OptimisticLockingFailureException if it changed since
     *                                           {@code expectedVersion}
     */
    @Transactional
    public SaveOutcome update(PolicyCommand command, int expectedVersion) {
        PolicyEntity entity = repository.findById(command.id())
                .orElseThrow(() -> new PolicyNotFoundException(command.id()));

        if (entity.getVersion() != expectedVersion) {
            throw new OptimisticLockingFailureException(
                    "Policy " + command.id() + " is at version " + entity.getVersion()
                            + "; the edit was made against version " + expectedVersion);
        }

        Checked checked = check(command);
        if (!checked.ok()) {
            return new SaveOutcome(checked.violations(), null);
        }

        entity.setName(command.name());
        entity.setPriority(command.priority());
        entity.setEnabled(command.enabled());
        entity.setDefinition(codec.write(checked.definition()));
        repository.saveAndFlush(entity);

        return new SaveOutcome(List.of(), describe(entity, List.of()));
    }

    /**
     * Turns one policy on or off and changes nothing else about it.
     *
     * The definition is neither re-read nor re-validated, so a policy stored
     * broken can still be enabled. That is deliberate. Validation already has
     * two owners -- the codec for structure, the validator for semantics --
     * and a third check here would put "is this policy legal?" in three
     * places, which is the duplication that split was designed to avoid.
     * Nothing about enabling a broken policy is silent: it is listed with its
     * violations and `usable` false, and loadEnabled skips it and reports it
     * as skipped.
     *
     * @throws PolicyNotFoundException           if there is no such policy
     * @throws OptimisticLockingFailureException if it changed since
     *                                           {@code expectedVersion}
     */
    @Transactional
    public StoredPolicy setEnabled(String policyId, boolean enabled, int expectedVersion) {
        PolicyEntity entity = repository.findById(policyId)
                .orElseThrow(() -> new PolicyNotFoundException(policyId));

        if (entity.getVersion() != expectedVersion) {
            throw new OptimisticLockingFailureException(
                    "Policy " + policyId + " is at version " + entity.getVersion()
                            + "; the toggle was made against version " + expectedVersion);
        }

        entity.setEnabled(enabled);
        repository.saveAndFlush(entity);

        // describe after the flush, so the version reported back is the one
        // the administrator must send with their next edit.
        return describe(entity, violationsOf(entity));
    }

    /**
     * Every stored policy, enabled or not, usable or not, ordered by id.
     *
     * A policy that cannot be used is listed with its violations rather than
     * dropped: an administrator has to be able to see a broken policy in order
     * to fix it.
     */
    @Transactional(readOnly = true)
    public List<StoredPolicy> listAll() {
        return repository.findAll(Sort.by("id")).stream()
                .map(entity -> describe(entity, violationsOf(entity)))
                .toList();
    }

    @Transactional(readOnly = true)
    public StoredPolicy findOne(String policyId) {
        PolicyEntity entity = repository.findById(policyId)
                .orElseThrow(() -> new PolicyNotFoundException(policyId));
        return describe(entity, violationsOf(entity));
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Runs both validation stages over a submitted command, once.
     *
     * The parsed definition is handed back so the caller can write it with the
     * codec rather than storing the structure as it arrived. That round trip
     * is what makes the stored JSON canonical — wire names, fixed key order,
     * nulls omitted — whatever spacing or key order the administrator sent.
     */
    private Checked check(PolicyCommand command) {
        PolicyDefinitionCodec.ParseResult parsed = codec.readParsed(command.definition());
        if (!parsed.ok() || parsed.definition() == null) {
            return new Checked(null, parsed.violations());
        }

        ValidationResult validated = validator.validate(new Policy(
                command.id(), command.name(), command.scope(), command.type(),
                command.priority(), command.enabled(),
                parsed.definition().when(), parsed.definition().then()));

        return new Checked(parsed.definition(), validated.violations());
    }

    private record Checked(PolicyDefinition definition, List<PolicyViolation> violations) {

        boolean ok() {
            return violations.isEmpty() && definition != null;
        }
    }

    private List<PolicyViolation> violationsOf(PolicyEntity entity) {
        PolicyDefinitionCodec.ParseResult parsed = codec.read(entity.getDefinition());
        if (!parsed.ok() || parsed.definition() == null) {
            return parsed.violations();
        }
        return validator.validate(new Policy(
                entity.getId(), entity.getName(), entity.getScope(), entity.getType(),
                entity.getPriority(), entity.isEnabled(),
                parsed.definition().when(), parsed.definition().then())).violations();
    }

    private static StoredPolicy describe(PolicyEntity entity, List<PolicyViolation> violations) {
        return new StoredPolicy(
                entity.getId(), entity.getName(), entity.getScope(), entity.getType(),
                entity.getPriority(), entity.isEnabled(), entity.getVersion(), violations,
                entity.getDefinition());
    }

    /** A policy as an administrator submits it; the definition is not yet parsed. */
    public record PolicyCommand(
            String id, String name, Policy.Scope scope, Policy.Type type,
            int priority, boolean enabled, Object definition) {
    }

    /** Either the stored policy, or the reasons it was refused. Never both. */
    public record SaveOutcome(List<PolicyViolation> violations, StoredPolicy stored) {

        public boolean ok() {
            return violations.isEmpty();
        }
    }

    /** A stored policy, with the reasons it cannot be used if there are any. */
    /**
     * A stored policy as the administration screens see it. definition is the
     * JSON as stored, unparsed, so that a policy which no longer validates
     * can still be read in order to be fixed.
     */
    public record StoredPolicy(
            String id, String name, Policy.Scope scope, Policy.Type type,
            int priority, boolean enabled, int version, List<PolicyViolation> violations,
            String definition) {

        public boolean usable() {
            return violations.isEmpty();
        }
    }

    /** The outcome of a load: what is usable, and what was set aside. */
    public record LoadResult(List<Policy> policies, List<SkippedPolicy> skipped) {
    }

    /** A stored policy that could not be used, kept so it can be reported. */
    public record SkippedPolicy(String policyId, List<PolicyViolation> violations) {
    }
}
