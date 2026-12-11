package com.example.softwareproject.customer;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.catalog.CatalogImporter;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stories S-07 and S-27: customers, their purchase history, and the profile
 * vectors computed from it.
 *
 * A real database, because the thing most likely to be wrong is the mapping
 * of a 768-element float array to a PostgreSQL REAL[] column that carries a
 * CHECK constraint on its length. Synthetic fixtures in a temporary
 * directory, for the licensing reason recorded in CatalogImportIntegrationTest.
 */
class CustomerImportIntegrationTest extends AbstractIntegrationTest {

    private static final Path FIXTURES = Path.of("target", "test-fixtures");
    private static final int DIMENSIONS = 768;
    private static final String SOURCE_ONE = "0000aaa1";
    private static final String SOURCE_TWO = "0000bbb2";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CatalogImporter catalogImporter;

    @Autowired
    private CustomerImporter customerImporter;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private CustomerProfileRepository profiles;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void reset() throws IOException {
        jdbc.update("DELETE FROM bpr_candidate");
        jdbc.update("DELETE FROM interaction");
        jdbc.update("DELETE FROM customer_profile");
        jdbc.update("DELETE FROM customer WHERE source_customer_id IS NOT NULL");
        jdbc.update("DELETE FROM product");
        Files.createDirectories(FIXTURES);
        Files.deleteIfExists(FIXTURES.resolve("bpr_candidates.csv"));
        writeCatalogue();
        catalogImporter.importFrom(FIXTURES);
    }

    // ------------------------------------------------------------- customers

    @Test
    @DisplayName("Customers are imported with the dataset id kept separately from the key")
    void customersAreImported() throws IOException {
        writeCustomers();

        CustomerImporter.ImportSummary summary = customerImporter.importFrom(FIXTURES);

        assertEquals(2, summary.customersWritten());
        Customer imported = customers.findBySourceCustomerId(SOURCE_ONE).orElseThrow();
        assertNotNull(imported.getId(), "the key is the application's own UUID");
        assertEquals(CustomerRole.CUSTOMER, imported.getRole());
    }

    @Test
    @DisplayName("An imported customer keeps their age and states nothing about what they shop for")
    void importedCustomersKeepTheirAge() throws IOException {
        // The author's decision (increment 9): shopping-for is a stated
        // answer, and the dataset's customers never stated one. Storing a
        // guess there would assert something nobody said.
        writeCustomers();

        customerImporter.importFrom(FIXTURES);

        Customer imported = customers.findBySourceCustomerId(SOURCE_ONE).orElseThrow();
        assertEquals(34, imported.getAge());
        assertNull(imported.getShoppingFor());
    }

    @Test
    @DisplayName("Age is read by its column name, in the real fixture's order, and blank is null")
    void ageIsReadByName() throws IOException {
        // build_fixtures.py writes customer_id,club_member_status,age; reading
        // age by position would read the membership status.
        write("customers_subset.csv", """
                customer_id,club_member_status,age
                %s,ACTIVE,25
                %s,ACTIVE,
                """.formatted(SOURCE_ONE, SOURCE_TWO));
        writeInteractionsOnly();

        customerImporter.importFrom(FIXTURES);

        assertEquals(25, customers.findBySourceCustomerId(SOURCE_ONE).orElseThrow().getAge());
        assertNull(customers.findBySourceCustomerId(SOURCE_TWO).orElseThrow().getAge());
    }

    @Test
    @DisplayName("A re-import leaves an existing customer's age alone, so an age they stated survives (defect 52)")
    void reimportLeavesAgeAlone() throws IOException {
        // The author's decision: the dataset's age is a starting value,
        // written when the import creates the customer. Afterwards the
        // customer owns it: the demo account can change it in Preferences.
        writeCustomers();
        customerImporter.importFrom(FIXTURES);
        jdbc.update("UPDATE customer SET age = 40 WHERE source_customer_id = ?", SOURCE_ONE);
        write("customers_subset.csv", """
                customer_id,age,club_member_status
                %s,35,ACTIVE
                %s,27,ACTIVE
                """.formatted(SOURCE_ONE, SOURCE_TWO));

        customerImporter.importFrom(FIXTURES);

        assertEquals(40, customers.findBySourceCustomerId(SOURCE_ONE).orElseThrow().getAge());
    }

    @Test
    @DisplayName("A customer new to a re-import still gets the dataset's age")
    void reimportSetsAgeOfNewCustomers() throws IOException {
        write("customers_subset.csv", """
                customer_id,age,club_member_status
                %s,35,ACTIVE
                """.formatted(SOURCE_ONE));
        writeInteractionsOnly();
        customerImporter.importFrom(FIXTURES);
        write("customers_subset.csv", """
                customer_id,age,club_member_status
                %s,35,ACTIVE
                %s,27,ACTIVE
                """.formatted(SOURCE_ONE, SOURCE_TWO));

        customerImporter.importFrom(FIXTURES);

        assertEquals(27, customers.findBySourceCustomerId(SOURCE_TWO).orElseThrow().getAge());
    }

    @Test
    @DisplayName("An imported customer cannot sign in")
    void importedCustomersCannotSignIn() throws Exception {
        // They are data, not accounts. Giving 2,000 rows a usable shared
        // password would put 2,000 loginable accounts into the auth system for
        // the sake of a demonstration.
        writeCustomers();
        customerImporter.importFrom(FIXTURES);

        Customer imported = customers.findBySourceCustomerId(SOURCE_ONE).orElseThrow();

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"a-sufficiently-long-password"}
                                """.formatted(imported.getEmail())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("BPR candidate lists are imported against the application's own key")
    void bprCandidatesAreImported() throws IOException {
        writeCustomers();
        write("bpr_candidates.csv", """
                customer_id,article_id,rank,score
                %s,p1,1,2.77
                %s,p2,2,1.40
                %s,p2,1,0.98
                """.formatted(SOURCE_ONE, SOURCE_ONE, SOURCE_TWO));

        CustomerImporter.ImportSummary summary = customerImporter.importFrom(FIXTURES);

        assertEquals(3, summary.bprCandidatesWritten());
        UUID one = customers.findBySourceCustomerId(SOURCE_ONE).orElseThrow().getId();
        assertEquals(2, (int) jdbc.queryForObject(
                "SELECT count(*) FROM bpr_candidate WHERE customer_id = ?", Integer.class, one));
        assertEquals("p1", jdbc.queryForObject(
                "SELECT product_id FROM bpr_candidate WHERE customer_id = ? AND source_rank = 1",
                String.class, one));
    }

    @Test
    @DisplayName("A candidate for a product outside the catalogue is dropped")
    void bprCandidatesForUnknownProductsAreDropped() throws IOException {
        // The research pipeline selected 5,000 articles; 18 of them have no
        // embedding and are not imported, so a few of its recommendations
        // point at products this application does not hold.
        writeCustomers();
        write("bpr_candidates.csv", """
                customer_id,article_id,rank,score
                %s,p1,1,2.77
                %s,withdrawn,2,1.40
                """.formatted(SOURCE_ONE, SOURCE_ONE));

        assertEquals(1, customerImporter.importFrom(FIXTURES).bprCandidatesWritten());
    }

    @Test
    @DisplayName("A missing BPR file is not an error")
    void bprFileIsOptional() throws IOException {
        // The BPR source is allowed to return nothing; that is the normal
        // state for every account registered through the application.
        writeCustomers();

        assertEquals(0, customerImporter.importFrom(FIXTURES).bprCandidatesWritten());
    }

    @Test
    @DisplayName("Importing twice does not duplicate BPR candidates")
    void bprImportIsIdempotent() throws IOException {
        writeCustomers();
        write("bpr_candidates.csv", """
                customer_id,article_id,rank,score
                %s,p1,1,2.77
                """.formatted(SOURCE_ONE));

        customerImporter.importFrom(FIXTURES);
        customerImporter.importFrom(FIXTURES);

        assertEquals(1, (int) jdbc.queryForObject(
                "SELECT count(*) FROM bpr_candidate", Integer.class));
    }

    @Test
    @DisplayName("Importing twice leaves one row per customer")
    void importIsIdempotent() throws IOException {
        writeCustomers();
        customerImporter.importFrom(FIXTURES);
        customerImporter.importFrom(FIXTURES);

        assertEquals(2, customers.findAll().stream()
                .filter(customer -> customer.getSourceCustomerId() != null).count());
        assertEquals(4, (int) jdbc.queryForObject(
                "SELECT count(*) FROM interaction", Integer.class),
                "interactions must not be duplicated by a second import");
    }

    // ----------------------------------------------------------- interactions

    @Test
    @DisplayName("Purchases are imported with their rebased timestamps")
    void interactionsAreImported() throws IOException {
        writeCustomers();

        CustomerImporter.ImportSummary summary = customerImporter.importFrom(FIXTURES);

        assertEquals(4, summary.interactionsWritten());
        assertEquals(4, (int) jdbc.queryForObject(
                "SELECT count(*) FROM interaction WHERE kind = 'PURCHASE'", Integer.class));
        assertNotNull(jdbc.queryForObject(
                "SELECT max(occurred_at) FROM interaction", java.sql.Timestamp.class));
    }

    // --------------------------------------------------------------- profiles

    @Test
    @DisplayName("A re-import replaces imported history and keeps what the customer did (defect 32)")
    void reimportKeepsLiveInteractions() throws IOException {
        // CUSTOMER_IMPORT runs on the scheduler, so a re-import can come at any
        // time. It used to delete every interaction of an imported customer,
        // and the demonstration account is an imported customer.
        writeCustomers();
        customerImporter.importFrom(FIXTURES);
        UUID demo = customers.findByEmailIgnoreCase("demo@example.com").orElseThrow().getId();
        activity.record(demo, "p2", InteractionKind.LIKE);
        activity.record(demo, "p1", InteractionKind.WISHLIST);

        // The dataset changes between the imports: the demo customer's
        // imported history is now a single purchase of p2.
        write("interactions.csv", """
                t_dat,customer_id,article_id,occurred_at,kind
                2020-09-25,%s,p2,2026-12-05T00:00:00Z,PURCHASE
                """.formatted(SOURCE_ONE));
        customerImporter.importFrom(FIXTURES);

        assertEquals(List.of("LIKE p2", "WISHLIST p1"), jdbc.queryForList("""
                SELECT kind || ' ' || product_id FROM interaction
                 WHERE customer_id = ? AND kind <> 'PURCHASE' ORDER BY kind
                """, String.class, demo), "the demo account's own interactions were deleted by the import");
        assertEquals(List.of("p2"), jdbc.queryForList("""
                SELECT product_id FROM interaction WHERE customer_id = ? AND kind = 'PURCHASE'
                """, String.class, demo), "the imported history was not replaced");
    }

    @Test
    @DisplayName("An interaction made while an import runs survives in the profile (defect 31)")
    void concurrentInteractionSurvivesTheImport() throws Exception {
        // The interaction below is made by the demonstration account, the only
        // imported customer who can sign in, and is held uncommitted while a
        // re-import starts. After both finish, the profile must be computed
        // from a history that includes it.
        //
        // One order is exercised: the interaction first, the import waiting.
        // The import waits in its history phase, on the demo row's UPDATE at
        // the flush, before any history is replaced; its profile phase's lock
        // is not what this test depends on. What fails without the fix is the
        // importer writing the profile from the file's history alone.
        //
        // Today the import re-hashes the demo password, an UPDATE of the
        // customer row that makes the import wait here until the interaction
        // commits. That is what this test found keeping the race closed in
        // practice, and it is not a protection anyone chose. This test asserts
        // the property itself, so moving that write cannot silently reopen it.
        writeCustomers();
        customerImporter.importFrom(FIXTURES);
        UUID one = customers.findBySourceCustomerId(SOURCE_ONE).orElseThrow().getId();

        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger browsingPid = new java.util.concurrent.atomic.AtomicInteger();
        Thread browsing = new Thread(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            activity.record(one, "p2", InteractionKind.LIKE);
            browsingPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            held.countDown();
            try {
                release.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        browsing.start();
        assertTrue(held.await(10, TimeUnit.SECONDS));

        CompletableFuture<CustomerImporter.ImportSummary> reimport;
        try {
            reimport = CompletableFuture.supplyAsync(() -> customerImporter.importFrom(FIXTURES));
            // Release only once the import's session is waiting on this one,
            // observed through pg_blocking_pids rather than any ungranted lock
            // on the server.
            assertTrue(eventually(() -> Boolean.TRUE.equals(jdbc.queryForObject(
                            "SELECT EXISTS (SELECT 1 FROM pg_stat_activity WHERE ? = ANY (pg_blocking_pids(pid)))",
                            Boolean.class, browsingPid.get()))),
                    "the import never waited for the interaction");
        } finally {
            // Always, so a failed assertion above does not leave a transaction
            // holding the customer's lock for the next test to wait behind.
            release.countDown();
            browsing.join(10_000);
        }
        reimport.get(60, TimeUnit.SECONDS);

        int history = jdbc.queryForObject(
                "SELECT count(*) FROM interaction WHERE customer_id = ?", Integer.class, one);
        assertEquals(3, history, "two imported purchases and the like");
        CustomerProfile profile = profiles.findById(one).orElseThrow();
        assertEquals(history, profile.getInteractionCount(),
                "the profile was written from a history without the interaction");
        assertTrue(profile.getVector()[1] > 0.0f, "the liked product p2 is missing from the profile");
    }

    @Test
    @DisplayName("A profile is written for each customer, 768-dimensional and unit length")
    void profilesAreWritten() throws IOException {
        writeCustomers();

        CustomerImporter.ImportSummary summary = customerImporter.importFrom(FIXTURES);

        assertEquals(2, summary.profilesWritten());
        Customer one = customers.findBySourceCustomerId(SOURCE_ONE).orElseThrow();
        CustomerProfile profile = profiles.findById(one.getId()).orElseThrow();

        assertEquals(DIMENSIONS, profile.getVector().length);
        assertEquals(2, profile.getInteractionCount());

        double norm = 0.0;
        for (float value : profile.getVector()) {
            norm += (double) value * value;
        }
        assertEquals(1.0, Math.sqrt(norm), 1e-4);
    }

    @Test
    @DisplayName("The vector survives the round trip through the REAL[] column")
    void vectorRoundTripsThroughPostgres() throws IOException {
        // The column is REAL[] with CHECK (array_length(vector, 1) = 768).
        // A mapping that silently stored fewer elements, or reordered them,
        // would still produce a readable profile and completely wrong
        // recommendations.
        writeCustomers();
        customerImporter.importFrom(FIXTURES);

        Customer one = customers.findBySourceCustomerId(SOURCE_ONE).orElseThrow();
        float[] viaJpa = profiles.findById(one.getId()).orElseThrow().getVector();
        Integer lengthInDatabase = jdbc.queryForObject(
                "SELECT array_length(vector, 1) FROM customer_profile WHERE customer_id = ?",
                Integer.class, one.getId());

        assertEquals(DIMENSIONS, lengthInDatabase);
        assertEquals(DIMENSIONS, viaJpa.length);
        // p1 is the only product this customer bought twice as heavily, so the
        // first dimension dominates and the sign is not flipped.
        assertTrue(viaJpa[0] > 0.0f, "expected a positive first component, got " + viaJpa[0]);
    }

    @Test
    @DisplayName("A customer whose history is all unknown products gets no profile row")
    void customerWithNoUsableHistoryHasNoProfile() throws IOException {
        writeCustomersWithUnknownProducts();

        CustomerImporter.ImportSummary summary = customerImporter.importFrom(FIXTURES);

        assertEquals(1, summary.customersWritten());
        assertEquals(0, summary.profilesWritten());
        Customer orphan = customers.findBySourceCustomerId(SOURCE_ONE).orElseThrow();
        assertTrue(profiles.findById(orphan.getId()).isEmpty(),
                "no profile is better than a profile of zeros");
    }

    // ----------------------------------------------------------- the demo account

    @Test
    @DisplayName("The demo account signs in and carries an imported customer's history")
    void demoAccountSignsInWithHistory() throws Exception {
        writeCustomers();
        customerImporter.importFrom(FIXTURES);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"demo@example.com","password":"demo-password-long-enough"}
                                """))
                .andExpect(status().isOk());

        Customer demo = customers.findByEmailIgnoreCase("demo@example.com").orElseThrow();
        assertEquals(SOURCE_ONE, demo.getSourceCustomerId(),
                "the demo account is one of the imported customers, not a separate row");
        assertTrue(profiles.findById(demo.getId()).isPresent(),
                "the point of the demo account is that it has a profile");
    }

    // ------------------------------------------------------------- the guards

    @Test
    @DisplayName("Importing customers before the catalogue is refused with a usable message")
    void customersCannotBeImportedBeforeProducts() throws IOException {
        jdbc.update("DELETE FROM product");
        writeCustomers();

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> customerImporter.importFrom(FIXTURES));

        assertTrue(thrown.getMessage().toLowerCase().contains("catalogue")
                        || thrown.getMessage().toLowerCase().contains("product"),
                thrown.getMessage());
        assertEquals(0, (int) jdbc.queryForObject(
                "SELECT count(*) FROM customer WHERE source_customer_id IS NOT NULL",
                Integer.class));
    }

    @Test
    @DisplayName("A customer cannot trigger the import")
    void customerCannotTriggerImport() throws Exception {
        String email = "shopper-" + java.util.UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"a-sufficiently-long-password","shoppingFor":"Ladieswear"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        String response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"a-sufficiently-long-password"}
                                """.formatted(email)))
                .andReturn().getResponse().getContentAsString();
        int start = response.indexOf("\"token\":\"") + 9;
        String token = response.substring(start, response.indexOf('"', start));

        mockMvc.perform(post("/api/admin/customers/import")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- fixtures

    @Autowired
    private CustomerActivityService activity;

    @Autowired
    private PlatformTransactionManager transactions;

    private static boolean eventually(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < until) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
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

        ByteBuffer buffer = ByteBuffer.allocate(2 * DIMENSIONS * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < 2; row++) {
            for (int d = 0; d < DIMENSIONS; d++) {
                buffer.putFloat(d == row ? 1.0f : 0.0f);
            }
        }
        Files.write(FIXTURES.resolve("product_vectors.bin"), buffer.array());
    }

    private void writeCustomers() throws IOException {
        write("customers_subset.csv", """
                customer_id,age,club_member_status
                %s,34,ACTIVE
                %s,27,ACTIVE
                """.formatted(SOURCE_ONE, SOURCE_TWO));
        write("interactions.csv", """
                t_dat,customer_id,article_id,occurred_at,kind
                2020-09-20,%s,p1,2026-12-01T00:00:00Z,PURCHASE
                2020-09-21,%s,p1,2026-12-02T00:00:00Z,PURCHASE
                2020-09-20,%s,p2,2026-12-01T00:00:00Z,PURCHASE
                2020-09-22,%s,p2,2026-12-03T00:00:00Z,PURCHASE
                """.formatted(SOURCE_ONE, SOURCE_ONE, SOURCE_TWO, SOURCE_TWO));
    }

    private void writeInteractionsOnly() throws IOException {
        write("interactions.csv", """
                t_dat,customer_id,article_id,occurred_at,kind
                2020-09-20,%s,p1,2026-12-01T00:00:00Z,PURCHASE
                2020-09-20,%s,p2,2026-12-01T00:00:00Z,PURCHASE
                """.formatted(SOURCE_ONE, SOURCE_TWO));
    }

    private void writeCustomersWithUnknownProducts() throws IOException {
        write("customers_subset.csv", """
                customer_id,age,club_member_status
                %s,34,ACTIVE
                """.formatted(SOURCE_ONE));
        write("interactions.csv", """
                t_dat,customer_id,article_id,occurred_at,kind
                2020-09-20,%s,withdrawn-product,2026-12-01T00:00:00Z,PURCHASE
                """.formatted(SOURCE_ONE));
    }

    private void write(String name, String content) throws IOException {
        Files.writeString(FIXTURES.resolve(name), content, StandardCharsets.UTF_8);
    }
}
