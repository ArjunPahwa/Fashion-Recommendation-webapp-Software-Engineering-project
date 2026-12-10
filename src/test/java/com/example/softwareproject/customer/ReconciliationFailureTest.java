package com.example.softwareproject.customer;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.catalog.CatalogImporter;
import com.example.softwareproject.scheduling.JobScheduler;
import com.example.softwareproject.scheduling.TriggerType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;

/**
 * Defect 35: a customer whose profile cannot be reconciled does not stop the
 * customers after it, and the run is not reported as succeeded.
 *
 * The failure is simulated, as in RecommendationExplanationFailureTest: no
 * real fault can be caused for one customer on demand, because a product
 * without a vector is skipped rather than an error. A spy on the profile
 * repository fails for the middle one of three customers. A class of its own,
 * because the spy changes the application context.
 */
class ReconciliationFailureTest extends AbstractIntegrationTest {

    private static final Path FIXTURES = Path.of("target", "test-fixtures");
    private static final int DIMENSIONS = 768;

    @MockitoSpyBean
    private CustomerProfileRepository profiles;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private CustomerActivityService activity;

    @Autowired
    private CatalogImporter catalogImporter;

    @Autowired
    private JobScheduler scheduler;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID before;
    private UUID failing;
    private UUID after;

    @BeforeEach
    void threeCustomers() throws IOException {
        jdbc.update("DELETE FROM job_run");
        jdbc.update("DELETE FROM interaction");
        jdbc.update("DELETE FROM customer_profile");
        jdbc.update("DELETE FROM bpr_candidate");
        jdbc.update("DELETE FROM product");
        Files.createDirectories(FIXTURES);
        writeCatalogue();
        catalogImporter.importFrom(FIXTURES);

        for (int i = 0; i < 3; i++) {
            UUID id = customers.save(Customer.register("reconcile-" + UUID.randomUUID() + "@example.com",
                    "not-a-usable-hash")).getId();
            activity.record(id, "p1", InteractionKind.LIKE);
        }
        // Stale profiles, so that a reconciled one is visible by its time.
        jdbc.update("UPDATE customer_profile SET last_updated = now() - interval '200 days'");

        List<UUID> ordered = jdbc.queryForList(
                "SELECT customer_id FROM customer_profile ORDER BY customer_id", UUID.class);
        before = ordered.get(0);
        failing = ordered.get(1);
        after = ordered.get(2);
        doThrow(new DataAccessResourceFailureException("simulated fault for one customer"))
                .when(profiles).findById(failing);
    }

    @Test
    @DisplayName("A failing customer does not stop those after it, and is named (defect 35)")
    void failingCustomerDoesNotBlockTheRest() {
        ReconciliationIncompleteException incomplete =
                assertThrows(ReconciliationIncompleteException.class, activity::reconcileProfiles);

        assertEquals(List.of(failing), incomplete.failedCustomerIds());
        assertTrue(reconciledRecently(before));
        assertTrue(reconciledRecently(after), "the customer after the failing one was never reached");
    }

    @Test
    @DisplayName("The run is recorded FAILED, naming the customers that failed (defect 35)")
    void runRecordNamesTheFailures() {
        Map<String, Object> was = jdbc.queryForMap(
                "SELECT enabled, max_attempts FROM job_definition WHERE name = 'PROFILE_RECONCILIATION'");
        jdbc.update("UPDATE job_definition SET enabled = true, max_attempts = 1 WHERE name = 'PROFILE_RECONCILIATION'");
        try {
            scheduler.trigger("PROFILE_RECONCILIATION", TriggerType.MANUAL, "test");
            scheduler.tick();

            Map<String, Object> run = jdbc.queryForMap(
                    "SELECT status, message FROM job_run WHERE job_name = 'PROFILE_RECONCILIATION'");
            assertTrue(List.of("FAILED", "FAILED_TERMINAL").contains(run.get("status")),
                    "not reported as succeeded: " + run);
            assertTrue(String.valueOf(run.get("message")).contains(failing.toString()),
                    "the run record does not name the failed customer: " + run);
            assertTrue(reconciledRecently(after));
        } finally {
            // Restore what was there, rather than a value of this test's own.
            jdbc.update("UPDATE job_definition SET enabled = ?, max_attempts = ? WHERE name = 'PROFILE_RECONCILIATION'",
                    was.get("enabled"), was.get("max_attempts"));
        }
    }

    private boolean reconciledRecently(UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT last_updated > now() - interval '1 minute' FROM customer_profile WHERE customer_id = ?",
                Boolean.class, id));
    }

    private void writeCatalogue() throws IOException {
        Files.writeString(FIXTURES.resolve("products.jsonl"), """
                {"id":"p1","name":"One","product_type":"Vest top",\
                "product_group":"Garment Upper body","colour_group":"Black",\
                "department":"Jersey Basic","detail_description":"First.","purchase_count":5}
                {"id":"p2","name":"Two","product_type":"Shorts",\
                "product_group":"Garment Lower body","colour_group":"Blue",\
                "department":"Denim","detail_description":"Second.","purchase_count":9}
                """, StandardCharsets.UTF_8);
        ByteBuffer buffer = ByteBuffer.allocate(2 * DIMENSIONS * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < 2; row++) {
            for (int d = 0; d < DIMENSIONS; d++) {
                buffer.putFloat(d == row ? 1.0f : 0.0f);
            }
        }
        Files.write(FIXTURES.resolve("product_vectors.bin"), buffer.array());
    }
}
