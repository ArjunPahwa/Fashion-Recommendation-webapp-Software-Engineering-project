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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stories S-08, S-09 and S-28: what a signed-in customer does, and how it
 * reaches their profile.
 *
 * Onboarding exists because of cold start. A new account has no purchase
 * history, so the BPR source has nothing for it and the visual source has no
 * query vector. Picking a few products and stating a colour gives both
 * something to work with on the first request rather than after a week of
 * browsing.
 */
class CustomerActivityIntegrationTest extends AbstractIntegrationTest {

    private static final Path FIXTURES = Path.of("target", "test-fixtures");
    private static final int DIMENSIONS = 768;
    private static final String PASSWORD = "a-sufficiently-long-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CatalogImporter catalogImporter;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private CustomerProfileRepository profiles;

    @Autowired
    private CustomerActivityService activity;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void reset() throws IOException {
        jdbc.update("DELETE FROM interaction");
        jdbc.update("DELETE FROM customer_profile");
        jdbc.update("DELETE FROM product");
        Files.createDirectories(FIXTURES);
        writeCatalogue();
        catalogImporter.importFrom(FIXTURES);
    }

    // ------------------------------------------------------------ preferences

    @Test
    @DisplayName("Preferences cannot be read without a token")
    void preferencesRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/me/preferences")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A customer states preferences and reads them back")
    void preferencesRoundTrip() throws Exception {
        String token = newCustomer();

        mockMvc.perform(put("/api/me/preferences")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"preferredColour":"Black","preferredProductGroup":"Dresses",
                                 "shoppingFor":"Sport","age":41}
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/me/preferences").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferredColour").value("Black"))
                .andExpect(jsonPath("$.preferredProductGroup").value("Dresses"))
                .andExpect(jsonPath("$.shoppingFor").value("Sport"))
                .andExpect(jsonPath("$.age").value(41));
    }

    @Test
    @DisplayName("A customer who states nothing has null preferences, not empty strings")
    void skippingOnboardingLeavesNullPreferences() throws Exception {
        // The policy engine treats null as "no preference" and a condition on
        // it is false. An empty string would be a value, and a policy could
        // match on it.
        String token = newCustomer();

        mockMvc.perform(get("/api/me/preferences").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferredColour").doesNotExist())
                .andExpect(jsonPath("$.preferredProductGroup").doesNotExist());
    }

    @Test
    @DisplayName("What a customer shops for is read back from registration")
    void shoppingForIsReadBack() throws Exception {
        String token = newCustomer();

        mockMvc.perform(get("/api/me/preferences").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.shoppingFor").value("Ladieswear"))
                .andExpect(jsonPath("$.age").doesNotExist());
    }

    @Test
    @DisplayName("Shopping-for can be changed but not removed: it is required, as at registration")
    void shoppingForCannotBeRemoved() throws Exception {
        String token = newCustomer();

        mockMvc.perform(put("/api/me/preferences")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preferredColour\":\"Black\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.shoppingFor").exists());
    }

    @Test
    @DisplayName("An age outside 16 to 120 is refused on the preferences screen too")
    void preferencesAgeIsBounded() throws Exception {
        String token = newCustomer();

        mockMvc.perform(put("/api/me/preferences")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shoppingFor\":\"Sport\",\"age\":12}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.age").exists());
    }

    @Test
    @DisplayName("One customer's preferences do not affect another's")
    void preferencesArePerCustomer() throws Exception {
        String first = newCustomer();
        String second = newCustomer();

        mockMvc.perform(put("/api/me/preferences")
                        .header("Authorization", "Bearer " + first)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preferredColour\":\"Black\",\"shoppingFor\":\"Ladieswear\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/me/preferences").header("Authorization", "Bearer " + second))
                .andExpect(jsonPath("$.preferredColour").doesNotExist());
    }

    // ----------------------------------------------------------- interactions

    @Test
    @DisplayName("Recording an interaction gives a new customer a profile")
    void firstInteractionCreatesAProfile() throws Exception {
        String token = newCustomer();

        mockMvc.perform(post("/api/me/interactions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"p1\",\"kind\":\"LIKE\"}"))
                .andExpect(status().isCreated());

        CustomerProfile profile = profiles.findById(idOf(token)).orElseThrow();
        assertEquals(DIMENSIONS, profile.getVector().length);
        assertEquals(1, profile.getInteractionCount());
        assertTrue(profile.getVector()[0] > 0.99f,
                "one like of p1 should put the profile on p1's vector");
    }

    @Test
    @DisplayName("A further interaction moves the profile")
    void profileIsRecomputedOnEveryInteraction() throws Exception {
        String token = newCustomer();
        like(token, "p1");
        float[] afterOne = profiles.findById(idOf(token)).orElseThrow().getVector().clone();

        like(token, "p2");
        float[] afterTwo = profiles.findById(idOf(token)).orElseThrow().getVector();

        assertNotEquals(afterOne[0], afterTwo[0],
                "liking a second product must change the profile");
        assertTrue(afterTwo[1] > 0.0f, "p2 should now contribute");
        assertEquals(2, profiles.findById(idOf(token)).orElseThrow().getInteractionCount());
    }

    @Test
    @DisplayName("An interaction with an unknown product is not found")
    void unknownProductIsRejected() throws Exception {
        mockMvc.perform(post("/api/me/interactions")
                        .header("Authorization", "Bearer " + newCustomer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"no-such-product\",\"kind\":\"LIKE\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("An unknown interaction kind is rejected")
    void unknownKindIsRejected() throws Exception {
        mockMvc.perform(post("/api/me/interactions")
                        .header("Authorization", "Bearer " + newCustomer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"p1\",\"kind\":\"ADMIRED\"}"))
                .andExpect(status().isBadRequest());
    }

    // --------------------------------------------------------- reconciliation

    @Test
    @DisplayName("Reconciliation recomputes a stored profile from the customer's history")
    void reconciliationRecomputesStoredProfiles() throws Exception {
        // The profile decays against the time it was computed, so a customer
        // who does nothing holds a vector that only a recompute corrects.
        // Simulated by overwriting the stored vector with something the
        // history does not support, and ageing it.
        String token = newCustomer();
        like(token, "p1");
        UUID id = idOf(token);
        jdbc.update("""
                UPDATE customer_profile
                   SET vector = array_fill(0.036084391::real, ARRAY[768]),
                       last_updated = now() - interval '200 days'
                 WHERE customer_id = ?
                """, id);

        int reconciled = activity.reconcileProfiles();

        assertTrue(reconciled >= 1, "at least this customer: " + reconciled);
        CustomerProfile profile = profiles.findById(id).orElseThrow();
        assertTrue(profile.getVector()[0] > 0.99f, "back on p1's vector");
        assertTrue(profile.getLastUpdated().isAfter(java.time.Instant.now().minusSeconds(60)),
                "stamped now, not left at its old time");
    }

    // ------------------------------------------- concurrent writers (defect 26)

    @Test
    @DisplayName("An interaction waits for the customer's lock before writing the profile (defect 26)")
    void interactionTakesTheCustomerLock() throws Exception {
        UUID id = idOf(newCustomer());

        try (HeldLock lock = holdCustomerLock(id)) {
            CompletableFuture<Void> interaction = CompletableFuture.runAsync(
                    () -> activity.record(id, "p1", InteractionKind.LIKE));

            // Observed, not timed: the interaction's session is waiting on
            // the holder's lock. A sleep followed by "not done yet" would pass
            // for any slow first query, lock or no lock.
            assertTrue(eventually(() -> blocks(lock.pid())),
                    "the interaction never waited for the customer's lock");
            assertFalse(interaction.isDone(),
                    "the interaction wrote while another writer held this customer's lock");

            lock.release();
            interaction.get(10, TimeUnit.SECONDS);
        }
        assertTrue(profiles.findById(id).isPresent());
    }

    @Test
    @DisplayName("Reconciliation locks each customer and commits them one at a time (defect 26)")
    void reconciliationCommitsPerCustomerUnderTheLock() throws Exception {
        String firstToken = newCustomer();
        String secondToken = newCustomer();
        like(firstToken, "p1");
        like(secondToken, "p1");
        List<UUID> ordered = jdbc.queryForList(
                "SELECT id FROM customer WHERE id IN (?, ?) ORDER BY id", UUID.class,
                idOf(firstToken), idOf(secondToken));
        UUID earlier = ordered.get(0);
        UUID later = ordered.get(1);
        for (UUID id : ordered) {
            jdbc.update("""
                    UPDATE customer_profile
                       SET vector = array_fill(0.036084391::real, ARRAY[768]),
                           last_updated = now() - interval '200 days'
                     WHERE customer_id = ?
                    """, id);
        }

        try (HeldLock lock = holdCustomerLock(later)) {
            CompletableFuture<Integer> reconciliation = CompletableFuture.supplyAsync(activity::reconcileProfiles);

            assertTrue(eventually(() -> reconciledRecently(earlier)),
                    "the earlier customer's corrected profile was not visible while reconciliation "
                            + "was still running: the run is one transaction");
            assertFalse(reconciliation.isDone(),
                    "reconciliation finished while a writer held the later customer's lock");
            assertFalse(reconciledRecently(later));

            lock.release();
            reconciliation.get(60, TimeUnit.SECONDS);
        }
        assertTrue(reconciledRecently(later));
    }

    // --------------------------------------------------------------- wishlist

    @Test
    @DisplayName("A wishlisted product appears in the wishlist")
    void wishlistAddAndList() throws Exception {
        String token = newCustomer();

        mockMvc.perform(post("/api/me/interactions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"p2\",\"kind\":\"WISHLIST\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/me/wishlist").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("p2"));
    }

    @Test
    @DisplayName("Removing from the wishlist removes it from the profile too")
    void wishlistRemovalRecomputesTheProfile() throws Exception {
        // Wishlist membership is "has a WISHLIST interaction", so removing
        // deletes those rows. The consequence, accepted deliberately: a
        // removed item stops influencing the profile, which is what removing
        // it means.
        String token = newCustomer();
        wishlist(token, "p1");
        wishlist(token, "p2");

        mockMvc.perform(delete("/api/me/wishlist/p2").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/me/wishlist").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.length()").value(1));
        CustomerProfile profile = profiles.findById(idOf(token)).orElseThrow();
        assertEquals(1, profile.getInteractionCount());
        assertTrue(profile.getVector()[0] > 0.99f, "only p1 should remain");
    }

    @Test
    @DisplayName("Removing the last wishlisted product leaves no profile")
    void removingEverythingLeavesNoProfile() throws Exception {
        String token = newCustomer();
        wishlist(token, "p1");

        mockMvc.perform(delete("/api/me/wishlist/p1").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        assertTrue(profiles.findById(idOf(token)).isEmpty(),
                "no interactions means no profile, not a profile of zeros");
    }

    // -------------------------------------------------------------- onboarding

    @Test
    @DisplayName("The onboarding sample spans product groups and is the same every time")
    void onboardingSampleIsDiverseAndDeterministic() throws Exception {
        // These fixture products carry no index group, so the customer's own
        // group has nothing to show and the whole catalogue is sampled.
        String token = newCustomer();

        String first = mockMvc.perform(get("/api/onboarding/products")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        String second = mockMvc.perform(get("/api/onboarding/products")
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();

        assertEquals(first, second, "the picker must not reshuffle between requests");
        // One from each group rather than two from the popular one: a profile
        // built from near-identical products points everyone at the same place.
        assertTrue(first.contains("Garment Upper body") && first.contains("Garment Lower body"),
                first);
    }

    @Test
    @DisplayName("Onboarding shows a shopper products from the index group they shop for")
    void onboardingFollowsShoppingFor() throws Exception {
        // The author's decision: without it a Menswear shopper is shown
        // Ladieswear, likes it, and the Menswear policy then excludes every
        // candidate VISUAL finds. The policy remains the only thing that
        // removes products from recommendations.
        String token = newCustomer();
        jdbc.update("UPDATE product SET index_group = 'Ladieswear'");
        jdbc.update("UPDATE product SET index_group = 'Menswear' WHERE product_group = 'Garment Lower body'");
        mockMvc.perform(put("/api/me/preferences")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shoppingFor\":\"Menswear\"}"))
                .andExpect(status().isOk());

        String sample = mockMvc.perform(get("/api/onboarding/products")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andReturn().getResponse().getContentAsString();

        assertTrue(sample.contains("Garment Lower body") && !sample.contains("Garment Upper body"), sample);
    }

    // ---------------------------------------------------------------- helpers

    @Autowired
    private PlatformTransactionManager transactions;

    /** A second writer: holds the customer row's lock until released. */
    private HeldLock holdCustomerLock(UUID id) throws InterruptedException {
        java.util.concurrent.atomic.AtomicInteger pid = new java.util.concurrent.atomic.AtomicInteger();
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            // NO KEY UPDATE, not UPDATE: inserting an interaction takes a key
            // share lock on the customer through its foreign key, which
            // FOR UPDATE would block on its own. This lock conflicts only
            // with an explicit lock, which is what is being tested.
            jdbc.queryForList("SELECT id FROM customer WHERE id = ? FOR NO KEY UPDATE", id);
            pid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            held.countDown();
            try {
                release.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        holder.start();
        assertTrue(held.await(10, TimeUnit.SECONDS), "could not take the lock");
        return new HeldLock(release, holder, pid.get());
    }

    /** Whether any other session is waiting on a lock the given session holds. */
    private boolean blocks(int pid) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM pg_stat_activity WHERE ? = ANY (pg_blocking_pids(pid)))",
                Boolean.class, pid));
    }

    private record HeldLock(CountDownLatch latch, Thread holder, int pid) implements AutoCloseable {
        void release() throws InterruptedException {
            latch.countDown();
            holder.join(10_000);
        }

        @Override
        public void close() throws InterruptedException {
            release();
        }
    }

    private boolean reconciledRecently(UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT last_updated > now() - interval '1 minute' FROM customer_profile WHERE customer_id = ?",
                Boolean.class, id));
    }

    private static boolean eventually(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < until) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(50);
        }
        return false;
    }

    private void like(String token, String productId) throws Exception {
        record(token, productId, "LIKE");
    }

    private void wishlist(String token, String productId) throws Exception {
        record(token, productId, "WISHLIST");
    }

    private void record(String token, String productId, String kind) throws Exception {
        mockMvc.perform(post("/api/me/interactions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","kind":"%s"}
                                """.formatted(productId, kind)))
                .andExpect(status().isCreated());
    }

    private UUID idOf(String token) throws Exception {
        String response = mockMvc.perform(get("/api/me")
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        int start = response.indexOf("\"id\":\"") + 6;
        return UUID.fromString(response.substring(start, response.indexOf('"', start)));
    }

    private String newCustomer() throws Exception {
        String email = "shopper-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","shoppingFor":"Ladieswear"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());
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

        ByteBuffer buffer = ByteBuffer.allocate(2 * DIMENSIONS * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < 2; row++) {
            for (int d = 0; d < DIMENSIONS; d++) {
                buffer.putFloat(d == row ? 1.0f : 0.0f);
            }
        }
        Files.write(FIXTURES.resolve("product_vectors.bin"), buffer.array());
    }
}
