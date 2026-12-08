package com.example.softwareproject.orchestration;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.policy.Candidate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two sources that read from the database.
 *
 * Story S-29.
 */
class CandidateSourceIntegrationTest extends AbstractIntegrationTest {

    private static final UUID CUSTOMER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STRANGER = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Autowired
    private PopularityCandidateSource popularity;

    @Autowired
    private BprCandidateSource bpr;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM bpr_candidate");
        jdbc.update("DELETE FROM interaction");
        jdbc.update("DELETE FROM customer_profile");
        jdbc.update("DELETE FROM customer WHERE id IN (?, ?)", CUSTOMER, STRANGER);
        jdbc.update("DELETE FROM product");

        product("p-low", 1, true);
        product("p-high", 100, true);
        product("p-mid", 50, true);
        product("p-gone", 90, false);
        customer(CUSTOMER, "one@imported.invalid");
        customer(STRANGER, "two@imported.invalid");
    }

    // ------------------------------------------------------------- popularity

    @Test
    @DisplayName("It is the popularity source")
    void popularityIdentifiesItself() {
        assertEquals(Candidate.Source.POPULARITY, popularity.source());
    }

    @Test
    @DisplayName("The most purchased products come first, ties broken by id")
    void mostPurchasedFirst() {
        List<SourceCandidate> candidates = popularity.retrieve(request(10));

        assertEquals(List.of("p-high", "p-gone", "p-mid", "p-low"),
                candidates.stream().map(SourceCandidate::productId).toList());
        assertEquals(1, candidates.get(0).rank());
        assertEquals(100.0, candidates.get(0).score());
    }

    @Test
    @DisplayName("An unavailable product is still proposed; excluding it is the policy engine's job")
    void popularityDoesNotFilterUnavailable() {
        // Proposal section 5.1 names "never recommend an unavailable item" as
        // a hard constraint, which means a policy. A source that filtered
        // here would be making a recommendation decision outside the engine,
        // and the behaviour could no longer be changed without a deployment.
        assertTrue(popularity.retrieve(request(10)).stream()
                        .anyMatch(candidate -> candidate.productId().equals("p-gone")),
                "the source proposes; the policy engine decides");
    }

    @Test
    @DisplayName("Popularity respects the limit")
    void popularityRespectsTheLimit() {
        assertEquals(2, popularity.retrieve(request(2)).size());
    }

    // -------------------------------------------------------------------- BPR

    @Test
    @DisplayName("It is the BPR source")
    void bprIdentifiesItself() {
        assertEquals(Candidate.Source.BPR, bpr.source());
    }

    @Test
    @DisplayName("A customer's precomputed candidates come back in rank order")
    void bprReturnsPrecomputedCandidates() {
        bprCandidate(CUSTOMER, "p-mid", 1, 2.77);
        bprCandidate(CUSTOMER, "p-low", 2, 1.40);
        bprCandidate(STRANGER, "p-high", 1, 9.99);

        List<SourceCandidate> candidates = bpr.retrieve(request(10));

        assertEquals(List.of("p-mid", "p-low"),
                candidates.stream().map(SourceCandidate::productId).toList());
        assertEquals(1, candidates.get(0).rank());
        assertEquals(2.77, candidates.get(0).score(), 1e-9);
    }

    @Test
    @DisplayName("A customer the model never saw gets nothing, and that is not an error")
    void bprIsEmptyForAnUnknownCustomer() {
        // Every account registered through the application is in this
        // position: matrix factorisation has no factors for a customer absent
        // from training. The orchestrator continues with the other sources.
        assertTrue(bpr.retrieve(request(10)).isEmpty());
    }

    @Test
    @DisplayName("BPR respects the limit even though the pipeline wrote only ten")
    void bprRespectsTheLimit() {
        bprCandidate(CUSTOMER, "p-mid", 1, 2.77);
        bprCandidate(CUSTOMER, "p-low", 2, 1.40);
        bprCandidate(CUSTOMER, "p-high", 3, 1.10);

        assertEquals(2, bpr.retrieve(request(2)).size());
    }

    @Test
    @DisplayName("A request with no customer gets no BPR candidates")
    void bprNeedsACustomer() {
        bprCandidate(CUSTOMER, "p-mid", 1, 2.77);

        assertTrue(bpr.retrieve(new RetrievalRequest(null, null, null, 10)).isEmpty());
    }

    // ---------------------------------------------------------------- helpers

    private static RetrievalRequest request(int limit) {
        return new RetrievalRequest(CUSTOMER, null, null, limit);
    }

    private void product(String id, int purchaseCount, boolean available) {
        jdbc.update("""
                INSERT INTO product (id, name, product_type, product_group, colour_group,
                                     department, detail_description, available, purchase_count)
                VALUES (?, ?, 'Type', 'Group', 'Black', 'Dept', 'Text', ?, ?)
                """, id, id, available, purchaseCount);
    }

    private void customer(UUID id, String email) {
        jdbc.update("""
                INSERT INTO customer (id, email, password_hash, role, source_customer_id)
                VALUES (?, ?, 'not-a-usable-hash', 'CUSTOMER', ?)
                """, id, email, id.toString());
    }

    private void bprCandidate(UUID customerId, String productId, int rank, double score) {
        jdbc.update("""
                INSERT INTO bpr_candidate (customer_id, product_id, source_rank, score)
                VALUES (?, ?, ?, ?)
                """, customerId, productId, rank, score);
    }
}
