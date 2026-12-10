package com.example.softwareproject.scheduling;

import com.example.softwareproject.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The cron timers, switched on. Every other test runs with them off
 * (app.scheduler.timers-enabled=false, defect 34), so this is the only place
 * that registering a schedule is tested at all.
 *
 * The timers are cancelled after each test, so that this class's application
 * context, which Spring caches, has no timer left to fire during a later test.
 * The database is left as the migrations seed it, not cleared.
 * The schedules registered here are the seeded 03:00 UTC one and the first of
 * January, so none falls inside a test in any case.
 */
@TestPropertySource(properties = "app.scheduler.timers-enabled=true")
class SchedulerTimersTest extends AbstractIntegrationTest {

    private static final String NEW_YEAR = "0 0 0 1 1 *";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JobTimers timers;

    @Autowired
    private JobStore store;

    @Autowired
    private JobAdministration administration;

    @Autowired
    private SchedulingConfiguration.SchedulerStartup startup;

    @BeforeEach
    void seeded() throws Exception {
        jdbc.update("DELETE FROM job_run");
        restoreSeed();
    }

    /** The state the migrations leave: V5's seed, then V10. */
    private void restoreSeed() throws Exception {
        jdbc.update("""
                UPDATE job_definition SET enabled = false, cron_expression = NULL, version = 0
                 WHERE name IN ('CATALOGUE_IMPORT', 'CUSTOMER_IMPORT', 'PROFILE_RECONCILIATION')
                """);
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/migration/V10__nightly_reconciliation.sql")));
    }

    @AfterEach
    void cancelTimers() throws Exception {
        restoreSeed();
        // Registering a disabled copy cancels a timer without touching the row.
        store.definitions().forEach(definition -> timers.register(new JobDefinition(
                definition.name(), null, false, definition.dependsOn(), definition.maxAttempts(),
                definition.backoffSeconds(), definition.maxDurationMs(), definition.lastSucceededAt(),
                definition.version())));
    }

    @Test
    @DisplayName("At startup the seeded schedule is registered: reconciliation at 03:00 UTC")
    void seededScheduleRegistersAtStartup() {
        startup.start();

        assertEquals(Map.of("PROFILE_RECONCILIATION", "0 0 3 * * *"), timers.registered());
    }

    @Test
    @DisplayName("Saving a schedule registers its timer without a restart, and disabling removes it")
    void savedScheduleIsRegistered() {
        JobDefinition current = store.definition("PROFILE_RECONCILIATION").orElseThrow();

        JobDefinition saved = administration.update("PROFILE_RECONCILIATION", request(NEW_YEAR, true, current));
        assertEquals(NEW_YEAR, timers.registered().get("PROFILE_RECONCILIATION"));

        administration.update("PROFILE_RECONCILIATION", request(NEW_YEAR, false, saved));
        assertEquals(null, timers.registered().get("PROFILE_RECONCILIATION"));
    }

    private static JobDefinitionRequest request(String cron, boolean enabled, JobDefinition current) {
        return new JobDefinitionRequest(cron, enabled, current.dependsOn(), current.maxAttempts(),
                current.backoffSeconds(), current.maxDurationMs(), current.version());
    }
}
