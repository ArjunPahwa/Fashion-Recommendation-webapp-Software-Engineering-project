package com.example.softwareproject.policy;

import com.example.softwareproject.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Policies survive a round trip through PostgreSQL, and a policy stored broken
 * is skipped rather than fatal.
 *
 * A real database rather than a mock, because the thing under test is the
 * mapping to a jsonb column: an in-memory stand-in would accept a quoted
 * string and prove nothing.
 *
 * Written before PolicyEntity, PolicyRepository and PolicyStore exist.
 *
 * Stories S-21 and S-25.
 */
class PolicyPersistenceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private PolicyStore store;

    @Autowired
    private PolicyRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearPolicies() {
        jdbc.update("DELETE FROM policy");
    }

    private static Policy policy(String id, boolean enabled) {
        return new Policy(
                id, "summer dresses", Policy.Scope.CANDIDATE, Policy.Type.SOFT, 100, enabled,
                ConditionGroup.all(
                        new Condition(ConditionField.PRODUCT_GROUP,
                                Condition.Operator.EQ, "Dresses"),
                        new Condition(ConditionField.CONTEXT_SEASON,
                                Condition.Operator.EQ, "SUMMER")),
                PolicyAction.boost(0.2));
    }

    // ------------------------------------------------------------ round trips

    @Test
    @DisplayName("A policy survives a round trip through the database")
    void policyRoundTrips() {
        Policy original = policy("summer-dresses", true);

        ValidationResult saved = store.save(original);
        assertTrue(saved.isValid(), saved.codes().toString());

        List<Policy> loaded = store.loadEnabled().policies();

        assertEquals(1, loaded.size());
        assertEquals(original, loaded.get(0));
    }

    @Test
    @DisplayName("The definition is stored as jsonb, not as a quoted string")
    void definitionIsStoredAsJsonb() {
        // If the column were being written as text, or the value double
        // encoded, these jsonb path operators would return null. This is the
        // assertion that the mapping is right rather than merely working.
        store.save(policy("summer-dresses", true));

        String action = jdbc.queryForObject(
                "SELECT definition -> 'then' ->> 'action' FROM policy WHERE id = ?",
                String.class, "summer-dresses");
        Integer conditionCount = jdbc.queryForObject(
                "SELECT jsonb_array_length(definition -> 'when' -> 'all') FROM policy WHERE id = ?",
                Integer.class, "summer-dresses");

        assertEquals("BOOST", action);
        assertEquals(2, conditionCount);
    }

    @Test
    @DisplayName("A field is stored by wire name, so a constant can be renamed")
    void definitionStoresWireNames() {
        store.save(policy("summer-dresses", true));

        String field = jdbc.queryForObject(
                "SELECT definition -> 'when' -> 'all' -> 0 ->> 'field' FROM policy WHERE id = ?",
                String.class, "summer-dresses");

        assertEquals("product.product_group", field);
    }

    // --------------------------------------------------------------- disabled

    @Test
    @DisplayName("A policy saved without being enabled is stored disabled")
    void newPolicyIsInertUntilEnabled() {
        // The column defaults to false, but Hibernate always writes the field,
        // so the default never applies. The guarantee has to hold in Java.
        store.save(policy("summer-dresses", false));

        assertFalse(repository.findById("summer-dresses").orElseThrow().isEnabled());
        assertTrue(store.loadEnabled().policies().isEmpty(),
                "a disabled policy must not be loaded for evaluation");
    }

    @Test
    @DisplayName("Only enabled policies are loaded for evaluation")
    void onlyEnabledPoliciesAreLoaded() {
        store.save(policy("summer-dresses", true));
        store.save(policy("winter-coats", false));

        List<Policy> loaded = store.loadEnabled().policies();

        assertEquals(1, loaded.size());
        assertEquals("summer-dresses", loaded.get(0).id());
    }

    // ------------------------------------------------------------- validation

    @Test
    @DisplayName("An invalid policy is rejected on write and nothing is stored")
    void invalidPolicyIsNotStored() {
        // product.available is BOOLEAN, so GT is meaningless on it.
        Policy invalid = new Policy(
                "bad-policy", "nonsense", Policy.Scope.CANDIDATE, Policy.Type.SOFT, 10, true,
                ConditionGroup.all(new Condition(
                        ConditionField.PRODUCT_AVAILABLE, Condition.Operator.GT, 5)),
                PolicyAction.boost(0.2));

        ValidationResult result = store.save(invalid);

        assertFalse(result.isValid());
        assertTrue(repository.findById("bad-policy").isEmpty(),
                "a rejected policy must leave no row behind");
    }

    @Test
    @DisplayName("A policy stored with an unreadable definition is skipped, not fatal")
    void unreadableStoredPolicyIsSkipped() {
        // Valid JSON, invalid definition: the field is not in the registry.
        // This is how a policy goes bad in practice, by a hand edit or by a
        // field being removed from the registry in a later release.
        store.save(policy("summer-dresses", true));
        insertRawPolicy("hand-edited", """
                {"when":{"all":[{"field":"product.secret_margin","op":"EQ","value":1}]},
                 "then":{"action":"EXCLUDE"}}
                """);

        PolicyStore.LoadResult result = store.loadEnabled();

        assertEquals(1, result.policies().size(), "the good policy still loads");
        assertEquals("summer-dresses", result.policies().get(0).id());
        assertEquals(1, result.skipped().size(), "the bad policy is reported, not silently lost");
        assertEquals("hand-edited", result.skipped().get(0).policyId());
        assertTrue(result.skipped().get(0).violations().stream()
                        .anyMatch(v -> v.code().equals("definition.unknownField")),
                result.skipped().get(0).violations().toString());
    }

    @Test
    @DisplayName("A policy stored with a semantically illegal definition is skipped")
    void semanticallyIllegalStoredPolicyIsSkipped() {
        // Parses cleanly; EXISTS must not carry a value. The two validation
        // stages are both applied on load, not only on write.
        insertRawPolicy("exists-with-value", """
                {"when":{"all":[{"field":"product.colour_group","op":"EXISTS","value":"Black"}]},
                 "then":{"action":"EXCLUDE"}}
                """);

        PolicyStore.LoadResult result = store.loadEnabled();

        assertTrue(result.policies().isEmpty());
        assertEquals(1, result.skipped().size());
        assertTrue(result.skipped().get(0).violations().stream()
                        .anyMatch(v -> v.code().equals("condition.value.forbidden")),
                result.skipped().get(0).violations().toString());
    }

    // -------------------------------------------------------- optimistic lock

    @Test
    @DisplayName("Two edits to one policy from the same version: the second is rejected")
    void concurrentEditsAreRejected() {
        store.save(policy("summer-dresses", true));
        PolicyEntity stale = repository.findById("summer-dresses").orElseThrow();

        // Another administrator saves first. Done through SQL so the stale
        // instance above is genuinely stale rather than the same object.
        jdbc.update("UPDATE policy SET priority = 50, version = version + 1 WHERE id = ?",
                "summer-dresses");

        stale.setPriority(999);

        assertThrows(OptimisticLockingFailureException.class, () -> repository.saveAndFlush(stale));
        assertEquals(50, (int) jdbc.queryForObject(
                "SELECT priority FROM policy WHERE id = ?", Integer.class, "summer-dresses"),
                "the first edit must survive");
    }

    private void insertRawPolicy(String id, String definitionJson) {
        jdbc.update("""
                INSERT INTO policy (id, name, scope, type, priority, enabled, definition)
                VALUES (?, ?, 'CANDIDATE', 'HARD', 10, true, ?::jsonb)
                """, id, id, definitionJson);
    }
}
