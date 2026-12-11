package com.example.softwareproject.scheduling;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.customer.CustomerAdminFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
    private static final String PASSWORD = "a-sufficiently-long-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerAdminFactory adminFactory;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JobTimers timers;

    @Autowired
    private JobStore store;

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
    @DisplayName("A schedule saved over HTTP registers its timer without a restart, and disabling removes it")
    void scheduleSavedOverHttpIsRegistered() throws Exception {
        // Through the controller, not JobAdministration directly: nothing else
        // covers the path from a PUT to a registered timer.
        String token = adminToken();

        put(token, NEW_YEAR, true).andExpect(status().isOk());
        assertEquals(NEW_YEAR, timers.registered().get("PROFILE_RECONCILIATION"));

        put(token, NEW_YEAR, false).andExpect(status().isOk());
        assertEquals(null, timers.registered().get("PROFILE_RECONCILIATION"));
    }

    private ResultActions put(String token, String cron, boolean enabled) throws Exception {
        JobDefinition current = store.definition("PROFILE_RECONCILIATION").orElseThrow();
        return mockMvc.perform(MockMvcRequestBuilders.put("/api/admin/jobs/PROFILE_RECONCILIATION")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"cronExpression":"%s","enabled":%s,"dependsOn":null,
                         "maxAttempts":%d,"backoffSeconds":%d,"maxDurationMs":%d,"version":%d}
                        """.formatted(cron, enabled, current.maxAttempts(), current.backoffSeconds(),
                        current.maxDurationMs(), current.version())));
    }

    private String adminToken() throws Exception {
        String email = "admin-" + UUID.randomUUID() + "@example.com";
        adminFactory.createAdmin(email, PASSWORD);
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
}
