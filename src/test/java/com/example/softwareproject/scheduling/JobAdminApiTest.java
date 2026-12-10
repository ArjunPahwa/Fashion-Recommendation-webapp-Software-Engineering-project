package com.example.softwareproject.scheduling;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.customer.CustomerAdminFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Job management over HTTP, against the three real definitions migration V5
 * seeds.
 *
 * No run executes here: the application's tick is switched off in test
 * configuration, so a triggered run stays PENDING. That is what makes the
 * duplicate case deterministic, and execution is JobSchedulerTest's job.
 */
class JobAdminApiTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "a-sufficiently-long-password";
    private static final String JOBS = "/api/admin/jobs";
    private static final String NEW_YEAR = "0 0 0 1 1 *";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerAdminFactory adminFactory;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JobTimers timers;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM job_run");
        // JobSchedulerTest's own definitions, if it ran first in this JVM.
        jdbc.update("UPDATE job_definition SET depends_on = NULL WHERE name LIKE 'TEST_%'");
        jdbc.update("DELETE FROM job_definition WHERE name LIKE 'TEST_%'");
        // Back to V5's seed, every job disabled and unscheduled, which is
        // the state V10 starts from. seededDefinitions applies V10 itself:
        // restoring V10's result here would let it test this reset rather
        // than the migration, which is what it did until the reviewer found
        // it.
        jdbc.update("""
                UPDATE job_definition
                   SET enabled = false, cron_expression = NULL, last_succeeded_at = NULL,
                       version = 0, max_attempts = 3, backoff_seconds = 60,
                       depends_on = CASE name WHEN 'CUSTOMER_IMPORT' THEN 'CATALOGUE_IMPORT' END
                 WHERE name IN ('CATALOGUE_IMPORT', 'CUSTOMER_IMPORT', 'PROFILE_RECONCILIATION')
                """);
    }

    @Test
    @DisplayName("A customer cannot see or trigger jobs")
    void customersAreRefused() throws Exception {
        String token = customerToken();
        mockMvc.perform(get(JOBS).header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(JOBS + "/CATALOGUE_IMPORT/runs").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("The import jobs are seeded disabled and reconciliation nightly at 03:00 UTC, with customer"
            + " import depending on the catalogue, and time limits at ten times the measured maximum")
    void seededDefinitions() throws Exception {
        applyV10();
        mockMvc.perform(get(JOBS).header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[?(@.name == 'CATALOGUE_IMPORT')].dependsOn").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$[?(@.name == 'CUSTOMER_IMPORT')].dependsOn").value("CATALOGUE_IMPORT"))
                .andExpect(jsonPath("$[?(@.name == 'PROFILE_RECONCILIATION')].dependsOn").value(org.hamcrest.Matchers.contains((Object) null)))
                // CLAUDE.md section 3a: jobs that replace or destroy data wait
                // for a person; idempotent maintenance may be seeded enabled.
                .andExpect(jsonPath("$[?(@.enabled == true)].name").value(
                        org.hamcrest.Matchers.contains("PROFILE_RECONCILIATION")))
                .andExpect(jsonPath("$[?(@.name == 'PROFILE_RECONCILIATION')].cronExpression")
                        .value("0 0 3 * * *"))
                .andExpect(jsonPath("$[?(@.name == 'CATALOGUE_IMPORT')].cronExpression")
                        .value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$[?(@.name == 'CUSTOMER_IMPORT')].cronExpression")
                        .value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$[?(@.name == 'CATALOGUE_IMPORT')].maxDurationMs").value(60_000))
                .andExpect(jsonPath("$[?(@.name == 'CUSTOMER_IMPORT')].maxDurationMs").value(60_000))
                .andExpect(jsonPath("$[?(@.name == 'PROFILE_RECONCILIATION')].maxDurationMs").value(60_000));
    }

    @Test
    @DisplayName("Triggering a disabled job is refused with the SKIPPED run")
    void disabledTriggerIsSkipped() throws Exception {
        mockMvc.perform(post(JOBS + "/CATALOGUE_IMPORT/runs").header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("SKIPPED"))
                .andExpect(jsonPath("$.reason").value("DISABLED"));
    }

    @Test
    @DisplayName("Triggering an enabled job queues a run; triggering it again is a conflict")
    void triggerThenDuplicate() throws Exception {
        String token = adminToken();
        update(token, "CATALOGUE_IMPORT", null, true, null, 0).andExpect(status().isOk());

        mockMvc.perform(post(JOBS + "/CATALOGUE_IMPORT/runs").header("Authorization", "Bearer " + token))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.triggerType").value("MANUAL"))
                .andExpect(jsonPath("$.triggeredBy").isNotEmpty())
                .andExpect(jsonPath("$.attempt").value(1));

        mockMvc.perform(post(JOBS + "/CATALOGUE_IMPORT/runs").header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("SKIPPED"))
                .andExpect(jsonPath("$.reason").value("ALREADY_ACTIVE"));

        mockMvc.perform(get(JOBS + "/CATALOGUE_IMPORT/runs").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].status").value("SKIPPED"))
                .andExpect(jsonPath("$[1].status").value("PENDING"));
    }

    @Test
    @DisplayName("An unknown job is not found")
    void unknownJob() throws Exception {
        mockMvc.perform(post(JOBS + "/NO_SUCH_JOB/runs").header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("job_not_found"));
    }

    @Test
    @DisplayName("A dependency that closes a cycle is rejected on save")
    void cycleIsRejected() throws Exception {
        update(adminToken(), "CATALOGUE_IMPORT", null, false, "CUSTOMER_IMPORT", 0)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("job_definition_rejected"));

        assertEquals(null, jdbc.queryForObject(
                "SELECT depends_on FROM job_definition WHERE name = 'CATALOGUE_IMPORT'", String.class));
    }

    @Test
    @DisplayName("A self-dependency is rejected on save")
    void selfDependencyIsRejected() throws Exception {
        update(adminToken(), "PROFILE_RECONCILIATION", null, false, "PROFILE_RECONCILIATION", 0)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("job_definition_rejected"));
    }

    @Test
    @DisplayName("A dependency on a job that does not exist is rejected on save")
    void unknownDependencyIsRejected() throws Exception {
        update(adminToken(), "PROFILE_RECONCILIATION", null, false, "NO_SUCH_JOB", 0)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("job_definition_rejected"));
    }

    @Test
    @DisplayName("An invalid cron expression is rejected on save")
    void invalidCronIsRejected() throws Exception {
        update(adminToken(), "PROFILE_RECONCILIATION", "every night please", true, null, 0)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("job_definition_rejected"));
    }

    @Test
    @DisplayName("Saving a cron expression registers the timer without a restart")
    void cronIsRegisteredOnSave() throws Exception {
        update(adminToken(), "PROFILE_RECONCILIATION", NEW_YEAR, true, null, 0)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cronExpression").value(NEW_YEAR))
                .andExpect(jsonPath("$.version").value(1));

        assertEquals(NEW_YEAR, timers.registered().get("PROFILE_RECONCILIATION"));

        update(adminToken(), "PROFILE_RECONCILIATION", NEW_YEAR, false, null, 1)
                .andExpect(status().isOk());
        assertEquals(null, timers.registered().get("PROFILE_RECONCILIATION"));
    }

    @Test
    @DisplayName("An edit against a stale version is a conflict")
    void staleVersionIsAConflict() throws Exception {
        String token = adminToken();
        update(token, "PROFILE_RECONCILIATION", null, true, null, 0).andExpect(status().isOk());
        update(token, "PROFILE_RECONCILIATION", null, false, null, 0)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("version_conflict"));
    }

    @Test
    @DisplayName("A request missing a required field is rejected")
    void missingFieldIsRejected() throws Exception {
        mockMvc.perform(put(JOBS + "/PROFILE_RECONCILIATION")
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
    }

    @Test
    @DisplayName("Retry settings past the limits are rejected by the API (defect 25)")
    void retrySettingsAreBounded() throws Exception {
        String token = adminToken();
        for (String settings : List.of("\"maxAttempts\":11,\"backoffSeconds\":60",
                "\"maxAttempts\":3,\"backoffSeconds\":3601")) {
            mockMvc.perform(put(JOBS + "/PROFILE_RECONCILIATION")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"enabled\":false,\"cronExpression\":null,\"dependsOn\":null,"
                                    + settings + ",\"maxDurationMs\":240000,\"version\":0}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"));
        }
    }

    @Test
    @DisplayName("Retry settings past the limits are refused by the database too (defect 25)")
    void databaseBoundsRetrySettings() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "UPDATE job_definition SET max_attempts = 11 WHERE name = 'PROFILE_RECONCILIATION'"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "UPDATE job_definition SET backoff_seconds = 3601 WHERE name = 'PROFILE_RECONCILIATION'"));
    }

    @Test
    @DisplayName("V10 leaves a reconciliation schedule an administrator has set alone")
    void v10LeavesAnAdministratorsScheduleAlone() throws Exception {
        jdbc.update("UPDATE job_definition SET cron_expression = '0 30 2 * * *' WHERE name = 'PROFILE_RECONCILIATION'");

        applyV10();

        assertEquals(Boolean.FALSE, jdbc.queryForObject(
                "SELECT enabled FROM job_definition WHERE name = 'PROFILE_RECONCILIATION'", Boolean.class));
        assertEquals("0 30 2 * * *", jdbc.queryForObject(
                "SELECT cron_expression FROM job_definition WHERE name = 'PROFILE_RECONCILIATION'", String.class));
    }

    /** Runs the migration's own SQL against the state it was written for. */
    private void applyV10() throws java.io.IOException {
        jdbc.execute(java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/resources/db/migration/V10__nightly_reconciliation.sql")));
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions update(String token, String name, String cron, boolean enabled,
                                 String dependsOn, int version) throws Exception {
        return mockMvc.perform(put(JOBS + "/" + name)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"cronExpression":%s,"enabled":%s,"dependsOn":%s,
                         "maxAttempts":3,"backoffSeconds":60,"maxDurationMs":%d,"version":%d}
                        """.formatted(json(cron), enabled, json(dependsOn), currentLimit(name), version)));
    }

    /**
     * The job's own limit, sent back unchanged. A fixed value here once
     * overwrote the seeded limit, so whether seededDefinitions passed depended
     * on whether it ran before an update.
     */
    private int currentLimit(String name) {
        Integer limit = jdbc.queryForObject(
                "SELECT max_duration_ms FROM job_definition WHERE name = ?", Integer.class, name);
        return limit == null ? 600_000 : limit;
    }

    private static String json(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private String adminToken() throws Exception {
        String email = unique("admin");
        adminFactory.createAdmin(email, PASSWORD);
        return tokenFor(email);
    }

    private String customerToken() throws Exception {
        String email = unique("customer");
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());
        return tokenFor(email);
    }

    private String tokenFor(String email) throws Exception {
        String response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int start = response.indexOf("\"token\":\"") + 9;
        return response.substring(start, response.indexOf('"', start));
    }

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }
}
