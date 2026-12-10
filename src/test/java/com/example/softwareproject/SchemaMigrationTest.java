package com.example.softwareproject;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Story S-01: an empty PostgreSQL instance reaches the current schema through
 * migrations alone, and the schema's invariants are actually enforced.
 *
 * The container supplied by AbstractIntegrationTest starts empty, so a
 * passing run proves the migration set is self-sufficient rather than relying
 * on Hibernate to create anything.
 */
class SchemaMigrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void migrationCreatesEveryExpectedTable() {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables " +
                "WHERE table_schema = 'public' ORDER BY table_name",
                String.class);

        List<String> expected = List.of(
                "customer", "customer_profile", "explanation",
                "explanation_attempt", "interaction", "job_definition", "job_run", "policy",
                "policy_application", "product", "recommendation",
                "recommendation_item", "workflow_run",
                "workflow_source_result");

        for (String table : expected) {
            assertTrue(tables.contains(table), "missing table: " + table);
        }
    }

    @Test
    void flywayRecordsTheMigrationAsApplied() {
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success",
                Integer.class);

        assertTrue(applied != null && applied >= 1,
                "expected at least one successful migration");
    }

    @Test
    void emailUniquenessIgnoresCase() {
        String email = unique("Case");
        insertCustomer(email);

        assertThrows(DataIntegrityViolationException.class,
                () -> insertCustomer(email.toUpperCase()));
    }

    @Test
    void profileVectorMustHave768Dimensions() {
        String id = insertCustomer(unique("dims"));

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO customer_profile (customer_id, vector) " +
                "VALUES (?::uuid, ARRAY[1.0, 2.0]::real[])", id));

        int inserted = jdbc.update(
                "INSERT INTO customer_profile (customer_id, vector) " +
                "VALUES (?::uuid, array_fill(0.1::real, ARRAY[768]))", id);

        assertEquals(1, inserted);
    }

    @Test
    void roleIsConstrainedToKnownValues() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO customer (id, email, password_hash, role) " +
                "VALUES (?::uuid, ?, 'hash', 'WIZARD')",
                UUID.randomUUID().toString(), unique("role")));
    }

    @Test
    void newPolicyIsDisabledUntilExplicitlyEnabled() {
        String id = unique("policy");
        jdbc.update(
                "INSERT INTO policy (id, name, scope, type, priority, definition) " +
                "VALUES (?, 'test', 'CANDIDATE', 'HARD', 10, '{}'::jsonb)", id);

        Boolean enabled = jdbc.queryForObject(
                "SELECT enabled FROM policy WHERE id = ?", Boolean.class, id);

        assertFalse(enabled, "a new policy must not be enabled by default");
    }

    @Test
    void policyScopeIsConstrained() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO policy (id, name, scope, type, priority, definition) " +
                "VALUES (?, 'test', 'SOMEWHERE', 'HARD', 10, '{}'::jsonb)",
                unique("scope")));
    }

    /** Unique per run so repeated runs against a persistent test database do not collide. */
    private String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }

    private String insertCustomer(String email) {
        String id = UUID.randomUUID().toString();
        jdbc.update(
                "INSERT INTO customer (id, email, password_hash, role) " +
                "VALUES (?::uuid, ?, 'hash', 'CUSTOMER')", id, email);
        return id;
    }
}
