package com.example.softwareproject.orchestration;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.catalog.CatalogImporter;
import com.example.softwareproject.policy.Candidate;
import com.example.softwareproject.policy.Policy;
import com.example.softwareproject.policy.PolicyAction;
import com.example.softwareproject.policy.PolicyStore;
import com.example.softwareproject.policy.Condition;
import com.example.softwareproject.policy.ConditionField;
import com.example.softwareproject.policy.ConditionGroup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The orchestrator: sources in, a ranked list out, and the degradation
 * visible when something is missing.
 *
 * This is the test that proves the project's claim. `enablingAPolicyChangesTheResult`
 * enables a policy and the list changes with no restart and no code change —
 * which is the exit criterion for the whole contribution.
 *
 * Stories S-19, S-20.
 */
class RecommendationOrchestratorTest extends AbstractIntegrationTest {

    private static final Path FIXTURES = Path.of("target", "test-fixtures");
    private static final int DIMENSIONS = 768;
    private static final UUID CUSTOMER = UUID.fromString("33333333-3333-3333-3333-333333333333");

    @Autowired
    private RecommendationOrchestrator orchestrator;

    @Autowired
    private CatalogImporter catalogImporter;

    @Autowired
    private PolicyStore policies;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void seed() throws IOException {
        jdbc.update("DELETE FROM policy");
        jdbc.update("DELETE FROM bpr_candidate");
        jdbc.update("DELETE FROM interaction");
        jdbc.update("DELETE FROM customer_profile");
        jdbc.update("DELETE FROM customer WHERE id = ?", CUSTOMER);
        jdbc.update("DELETE FROM product");

        Files.createDirectories(FIXTURES);
        writeCatalogue();
        catalogImporter.importFrom(FIXTURES);

        jdbc.update("""
                INSERT INTO customer (id, email, password_hash, role)
                VALUES (?, 'orchestration@example.invalid', 'unusable', 'CUSTOMER')
                """, CUSTOMER);
    }

    // ------------------------------------------------------------ the basics

    @Test
    @DisplayName("A customer with no history still gets recommendations")
    void coldStartStillReturnsSomething() {
        // No profile, so the visual source is empty. No BPR rows, so that is
        // empty too. Popularity carries the request on its own, with no
        // branch anywhere testing whether this customer is new.
        Recommendations result = orchestrator.recommend(CUSTOMER, 10);

        assertFalse(result.products().isEmpty());
        assertEquals(List.of(Candidate.Source.POPULARITY), result.sourcesUsed());
        assertTrue(result.degraded(), "two of three sources returned nothing");
    }

    @Test
    @DisplayName("The most purchased product leads when popularity is the only source")
    void popularityOrdersTheResult() {
        assertEquals("p-high", orchestrator.recommend(CUSTOMER, 10).products().get(0));
    }

    @Test
    @DisplayName("The limit is respected")
    void limitIsRespected() {
        assertEquals(2, orchestrator.recommend(CUSTOMER, 2).products().size());
    }

    @Test
    @DisplayName("An empty catalogue gives an empty list, not an exception")
    void emptyCatalogueIsNotAnError() {
        // A degraded recommender is not a broken service. Returning an error
        // here would hide the cause and make a working fallback look like a
        // crash.
        jdbc.update("DELETE FROM product");

        Recommendations result = orchestrator.recommend(CUSTOMER, 10);

        assertTrue(result.products().isEmpty());
        assertTrue(result.degraded());
        assertEquals("NO_CANDIDATES", result.reason());
    }

    // -------------------------------------------------- the point of it all

    @Test
    @DisplayName("Enabling a policy changes the result, with no code change and no restart")
    void enablingAPolicyChangesTheResult() {
        List<String> before = orchestrator.recommend(CUSTOMER, 10).products();
        assertTrue(before.contains("p-high"));

        policies.save(new Policy("no-upper-body", "Exclude upper body",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, true,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_GROUP,
                        Condition.Operator.EQ, "Garment Upper body")),
                PolicyAction.exclude()));

        List<String> after = orchestrator.recommend(CUSTOMER, 10).products();

        assertFalse(after.contains("p-high"), "the excluded product must be gone");
        assertTrue(after.contains("p-low"), "everything else must remain");
    }

    @Test
    @DisplayName("A disabled policy has no effect")
    void disabledPolicyDoesNothing() {
        policies.save(new Policy("not-yet", "Exclude upper body",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, false,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_GROUP,
                        Condition.Operator.EQ, "Garment Upper body")),
                PolicyAction.exclude()));

        assertTrue(orchestrator.recommend(CUSTOMER, 10).products().contains("p-high"));
    }

    @Test
    @DisplayName("A soft policy reorders without removing")
    void softPolicyReorders() {
        policies.save(new Policy("favour-lower", "Favour lower body",
                Policy.Scope.CANDIDATE, Policy.Type.SOFT, 10, true,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_GROUP,
                        Condition.Operator.EQ, "Garment Lower body")),
                PolicyAction.boost(1.0)));

        List<String> after = orchestrator.recommend(CUSTOMER, 10).products();

        assertEquals("p-low", after.get(0), "the boosted product should lead");
        assertTrue(after.contains("p-high"), "a soft policy removes nothing");
    }

    @Test
    @DisplayName("Every policy effect is attributed")
    void effectsAreAttributed() {
        policies.save(new Policy("no-upper-body", "Exclude upper body",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, true,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_GROUP,
                        Condition.Operator.EQ, "Garment Upper body")),
                PolicyAction.exclude()));

        Recommendations result = orchestrator.recommend(CUSTOMER, 10);

        assertTrue(result.applications().stream()
                        .anyMatch(a -> a.policyId().equals("no-upper-body")
                                && a.productId().equals("p-high")),
                result.applications().toString());
    }

    // ------------------------------------------------------- source selection

    @Test
    @DisplayName("A pre-retrieval policy removes a source, and the response says so")
    void preRetrievalPolicyDisablesASource() {
        policies.save(new Policy("no-popularity", "Turn popularity off",
                Policy.Scope.PRE_RETRIEVAL, Policy.Type.HARD, 10, true,
                ConditionGroup.all(new Condition(ConditionField.USER_INTERACTION_COUNT,
                        Condition.Operator.GTE, 0)),
                PolicyAction.disableSource(List.of(Candidate.Source.POPULARITY))));

        Recommendations result = orchestrator.recommend(CUSTOMER, 10);

        assertTrue(result.products().isEmpty(),
                "every source is now either disabled or empty");
        assertTrue(result.degraded());
        assertFalse(result.sourcesUsed().contains(Candidate.Source.POPULARITY));
    }

    // ---------------------------------------------------------------- fixture

    private void writeCatalogue() throws IOException {
        Files.writeString(FIXTURES.resolve("products.jsonl"), """
                {"id":"p-high","name":"Top","product_type":"Vest top",\
                "product_group":"Garment Upper body","colour_group":"Black",\
                "department":"Jersey Basic","detail_description":"A top.","purchase_count":100}
                {"id":"p-low","name":"Shorts","product_type":"Shorts",\
                "product_group":"Garment Lower body","colour_group":"Blue",\
                "department":"Denim","detail_description":"Shorts.","purchase_count":5}
                {"id":"p-mid","name":"Socks","product_type":"Socks",\
                "product_group":"Socks & Tights","colour_group":"White",\
                "department":"Basics","detail_description":"Socks.","purchase_count":50}
                """, StandardCharsets.UTF_8);

        ByteBuffer buffer = ByteBuffer.allocate(3 * DIMENSIONS * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < 3; row++) {
            for (int d = 0; d < DIMENSIONS; d++) {
                buffer.putFloat(d == row ? 1.0f : 0.0f);
            }
        }
        Files.write(FIXTURES.resolve("product_vectors.bin"), buffer.array());
    }
}
