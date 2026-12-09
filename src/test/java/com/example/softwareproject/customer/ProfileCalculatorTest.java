package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.ProductVectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The profile vector: a weighted, time-decayed mean of the embeddings of the
 * products a customer has interacted with.
 *
 * Proposal section 5.4 requires "incremental preference-profile updates using
 * interaction weights and time decay". The weights and the half-life are
 * recorded in docs/process/delivery-plan.md.
 *
 * Plain unit tests. No Spring, no database: this is arithmetic, and arithmetic
 * is where a recommendation system quietly goes wrong.
 *
 * Story S-27.
 */
class ProfileCalculatorTest {

    private static final int DIMENSIONS = 768;
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    private final ProfileWeights weights = ProfileWeights.defaults();
    private final ProfileCalculator calculator = new ProfileCalculator(weights);

    // ------------------------------------------------------------- the basics

    @Test
    @DisplayName("A single interaction gives a profile equal to that product's vector")
    void oneInteractionGivesThatProductsVector() {
        ProductVectors vectors = vectorsOf("p1", unit(0));

        float[] profile = calculator.compute(
                List.of(interaction("p1", InteractionKind.PURCHASE, NOW)),
                vectors, NOW).orElseThrow();

        assertEquals(1.0f, profile[0], 1e-6);
        assertEquals(0.0f, profile[1], 1e-6);
    }

    @Test
    @DisplayName("The profile is always unit length")
    void profileIsNormalised() {
        ProductVectors vectors = vectorsOf("p1", unit(0), "p2", unit(1), "p3", unit(2));

        float[] profile = calculator.compute(List.of(
                interaction("p1", InteractionKind.PURCHASE, NOW),
                interaction("p2", InteractionKind.PURCHASE, NOW),
                interaction("p3", InteractionKind.LIKE, NOW)),
                vectors, NOW).orElseThrow();

        assertEquals(1.0, norm(profile), 1e-5);
    }

    @Test
    @DisplayName("A customer with no interactions has no profile")
    void noInteractionsGiveNoProfile() {
        assertTrue(calculator.compute(List.of(), vectorsOf("p1", unit(0)), NOW).isEmpty());
    }

    // ------------------------------------------------------- interaction kind

    @Test
    @DisplayName("A purchase counts for more than a view of a different product")
    void purchaseOutweighsView() {
        ProductVectors vectors = vectorsOf("bought", unit(0), "glanced", unit(1));

        float[] profile = calculator.compute(List.of(
                interaction("bought", InteractionKind.PURCHASE, NOW),
                interaction("glanced", InteractionKind.VIEW, NOW)),
                vectors, NOW).orElseThrow();

        assertTrue(profile[0] > profile[1],
                "the purchased product should dominate: " + profile[0] + " vs " + profile[1]);
        // 1.0 against 0.1 before normalising, so the ratio survives it.
        assertEquals(weights.weightFor(InteractionKind.PURCHASE)
                        / weights.weightFor(InteractionKind.VIEW),
                profile[0] / profile[1], 1e-4);
    }

    @Test
    @DisplayName("The four kinds are ordered purchase, wishlist, like, view")
    void kindsAreOrdered() {
        assertTrue(weights.weightFor(InteractionKind.PURCHASE)
                > weights.weightFor(InteractionKind.WISHLIST));
        assertTrue(weights.weightFor(InteractionKind.WISHLIST)
                > weights.weightFor(InteractionKind.LIKE));
        assertTrue(weights.weightFor(InteractionKind.LIKE)
                > weights.weightFor(InteractionKind.VIEW));
    }

    // -------------------------------------------------------------- the decay

    @Test
    @DisplayName("An interaction one half-life old counts half as much")
    void halfLifeHalvesTheWeight() {
        ProductVectors vectors = vectorsOf("recent", unit(0), "older", unit(1));
        Instant oneHalfLifeAgo = NOW.minus(Duration.ofDays(weights.halfLifeDays()));

        float[] profile = calculator.compute(List.of(
                interaction("recent", InteractionKind.PURCHASE, NOW),
                interaction("older", InteractionKind.PURCHASE, oneHalfLifeAgo)),
                vectors, NOW).orElseThrow();

        assertEquals(2.0, profile[0] / profile[1], 1e-4,
                "a purchase one half-life old should carry half the weight");
    }

    @Test
    @DisplayName("Two half-lives quarter the weight")
    void decayIsExponential() {
        ProductVectors vectors = vectorsOf("recent", unit(0), "older", unit(1));
        Instant twoHalfLivesAgo = NOW.minus(Duration.ofDays(2L * weights.halfLifeDays()));

        float[] profile = calculator.compute(List.of(
                interaction("recent", InteractionKind.PURCHASE, NOW),
                interaction("older", InteractionKind.PURCHASE, twoHalfLivesAgo)),
                vectors, NOW).orElseThrow();

        assertEquals(4.0, profile[0] / profile[1], 1e-3);
    }

    @Test
    @DisplayName("A recent like can outweigh an ancient purchase")
    void recencyCanBeatKind() {
        // The point of combining the two: a purchase from years ago says less
        // about what someone wants now than something they liked today.
        ProductVectors vectors = vectorsOf("liked-today", unit(0), "bought-long-ago", unit(1));

        float[] profile = calculator.compute(List.of(
                interaction("liked-today", InteractionKind.LIKE, NOW),
                interaction("bought-long-ago", InteractionKind.PURCHASE,
                        NOW.minus(Duration.ofDays(400)))),
                vectors, NOW).orElseThrow();

        assertTrue(profile[0] > profile[1],
                "today's like should outweigh a purchase from 400 days ago");
    }

    @Test
    @DisplayName("An interaction dated in the future is not amplified")
    void futureDatesDoNotAmplify() {
        // Clock skew between the importer and the database should not hand a
        // product more than full weight.
        ProductVectors vectors = vectorsOf("now", unit(0), "future", unit(1));

        float[] profile = calculator.compute(List.of(
                interaction("now", InteractionKind.PURCHASE, NOW),
                interaction("future", InteractionKind.PURCHASE, NOW.plus(Duration.ofDays(30)))),
                vectors, NOW).orElseThrow();

        assertEquals(1.0, profile[0] / profile[1], 1e-4,
                "a future interaction should count the same as one happening now");
    }

    // ------------------------------------------------------------ degenerate

    @Test
    @DisplayName("Interactions so old they decay to nothing give no profile")
    void fullyDecayedHistoryGivesNoProfile() {
        // Rather than a vector of zeros, or a division by almost zero that
        // produces infinities and poisons every later similarity score.
        ProductVectors vectors = vectorsOf("ancient", unit(0));

        Optional<float[]> profile = calculator.compute(
                List.of(interaction("ancient", InteractionKind.VIEW,
                        NOW.minus(Duration.ofDays(20_000)))),
                vectors, NOW);

        assertTrue(profile.isEmpty());
    }

    @Test
    @DisplayName("Opposing vectors that cancel out give no profile")
    void cancellingVectorsGiveNoProfile() {
        // Two equally weighted opposite embeddings sum to zero. Normalising
        // that would be a division by zero.
        float[] east = unit(0);
        float[] west = new float[DIMENSIONS];
        west[0] = -1.0f;
        ProductVectors vectors = vectorsOf("east", east, "west", west);

        Optional<float[]> profile = calculator.compute(List.of(
                interaction("east", InteractionKind.PURCHASE, NOW),
                interaction("west", InteractionKind.PURCHASE, NOW)),
                vectors, NOW);

        assertTrue(profile.isEmpty());
    }

    @Test
    @DisplayName("An interaction with a product that has no vector is skipped")
    void productWithoutAVectorIsSkipped() {
        ProductVectors vectors = vectorsOf("known", unit(0));

        float[] profile = calculator.compute(List.of(
                interaction("known", InteractionKind.PURCHASE, NOW),
                interaction("not-in-catalogue", InteractionKind.PURCHASE, NOW)),
                vectors, NOW).orElseThrow();

        assertEquals(1.0f, profile[0], 1e-6);
        assertEquals(1.0, norm(profile), 1e-5);
    }

    @Test
    @DisplayName("Interactions in any order give the same profile, bit for bit")
    void orderDoesNotChangeTheResult() {
        // Floating-point addition is not associative, so summing in a
        // different order can give a different answer. The calculator sorts
        // before it sums, which is what makes a recomputation reproducible.
        ProductVectors vectors = vectorsOf("a", unit(0), "b", unit(1), "c", unit(2));
        var one = List.of(
                interaction("a", InteractionKind.PURCHASE, NOW),
                interaction("b", InteractionKind.LIKE, NOW.minus(Duration.ofDays(5))),
                interaction("c", InteractionKind.VIEW, NOW.minus(Duration.ofDays(50))));
        var other = List.of(one.get(2), one.get(0), one.get(1));

        float[] first = calculator.compute(one, vectors, NOW).orElseThrow();
        float[] second = calculator.compute(other, vectors, NOW).orElseThrow();

        for (int i = 0; i < DIMENSIONS; i++) {
            assertEquals(Float.floatToRawIntBits(first[i]), Float.floatToRawIntBits(second[i]),
                    "dimension " + i + " differs between orderings");
        }
    }

    // ---------------------------------------------------------------- helpers

    private static CustomerInteraction interaction(String productId, InteractionKind kind,
                                                   Instant occurredAt) {
        return new CustomerInteraction(productId, kind, occurredAt);
    }

    private static float[] unit(int dimension) {
        float[] vector = new float[DIMENSIONS];
        vector[dimension] = 1.0f;
        return vector;
    }

    private static double norm(float[] vector) {
        double total = 0.0;
        for (float value : vector) {
            total += (double) value * value;
        }
        return Math.sqrt(total);
    }

    /** Builds the in-memory vectors directly, without going through a file. */
    private static ProductVectors vectorsOf(Object... idsAndVectors) {
        List<String> ids = new java.util.ArrayList<>();
        float[][] rows = new float[idsAndVectors.length / 2][];
        for (int i = 0; i < idsAndVectors.length; i += 2) {
            ids.add((String) idsAndVectors[i]);
            rows[i / 2] = (float[]) idsAndVectors[i + 1];
        }
        return ProductVectors.of(ids, rows);
    }
}
