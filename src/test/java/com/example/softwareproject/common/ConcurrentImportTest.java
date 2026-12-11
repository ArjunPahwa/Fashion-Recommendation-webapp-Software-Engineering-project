package com.example.softwareproject.common;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.customer.CustomerAdminFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Defect 36: an import that finds another of its type running is refused
 * with 409, rather than running beside it. The HTTP import calls the importer
 * directly, outside the scheduler's one-active-run index, so the guard has to
 * be in the operation. Two customer imports side by side each delete only the
 * rows they can see and then both insert, duplicating every imported history.
 *
 * The other import is stood in for by a session holding that type's advisory
 * lock, which is exactly what a running import holds.
 */
class ConcurrentImportTest extends AbstractIntegrationTest {

    private static final Path FIXTURES = Path.of("target", "test-fixtures");
    private static final int DIMENSIONS = 768;
    private static final String PASSWORD = "a-sufficiently-long-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerAdminFactory adminFactory;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @BeforeEach
    void fixtures() throws IOException {
        Files.createDirectories(FIXTURES);
        Files.deleteIfExists(FIXTURES.resolve("bpr_candidates.csv"));
        writeCatalogue();
        Files.writeString(FIXTURES.resolve("customers_subset.csv"), """
                customer_id,age,club_member_status
                0000ccc3,30,ACTIVE
                """, StandardCharsets.UTF_8);
        Files.writeString(FIXTURES.resolve("interactions.csv"), """
                t_dat,customer_id,article_id,occurred_at,kind
                2020-09-20,0000ccc3,p1,2026-12-01T00:00:00Z,PURCHASE
                """, StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("A customer import while another runs is refused with 409 (defect 36)")
    void customerImportIsRefused() throws Exception {
        String token = adminToken();
        mockMvc.perform(post("/api/admin/catalog/import").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        refusedWhileHeld("CUSTOMER_IMPORT", "/api/admin/customers/import", token);
    }

    @Test
    @DisplayName("A catalogue import while another runs is refused with 409 (defect 36)")
    void catalogueImportIsRefused() throws Exception {
        refusedWhileHeld("CATALOGUE_IMPORT", "/api/admin/catalog/import", adminToken());
    }

    @Test
    @DisplayName("The import lock is held until the transaction ends, not released at once")
    void lockLastsTheTransaction() throws Exception {
        CountDownLatch taken = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread importing = new Thread(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            ImportLock.acquireOrRefuse(jdbc, "CATALOGUE_IMPORT");
            taken.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        importing.start();
        try {
            assertTrue(taken.await(10, TimeUnit.SECONDS));
            // From another connection: still held after the statement that took it.
            assertTrue(heldBySomeoneElse("CATALOGUE_IMPORT"));
        } finally {
            release.countDown();
            importing.join(10_000);
        }
        assertTrue(!heldBySomeoneElse("CATALOGUE_IMPORT"), "not released when the transaction ended");
    }

    private boolean heldBySomeoneElse(String importType) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM pg_locks
                                WHERE locktype = 'advisory' AND granted
                                  AND objid = hashtext(?)::oid)
                """, Boolean.class, importType));
    }

    private void refusedWhileHeld(String importType, String endpoint, String token) throws Exception {
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread running = new Thread(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?)) IS NULL", Boolean.class, importType);
            held.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        running.start();
        try {
            assertTrue(held.await(10, TimeUnit.SECONDS));
            mockMvc.perform(post(endpoint).header("Authorization", "Bearer " + token))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("import_already_running"));
        } finally {
            release.countDown();
            running.join(10_000);
        }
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
