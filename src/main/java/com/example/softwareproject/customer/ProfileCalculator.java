package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.ProductVectors;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Builds a customer's profile vector from what they have done.
 *
 * Plain arithmetic with no Spring and no database, so it can be tested
 * directly. Story S-27.
 */
public class ProfileCalculator {

    /**
     * Below this, the weighted sum is treated as no profile at all.
     *
     * Two different histories land here. One is a history old enough that
     * every term has decayed to nothing: 20,000 days at a 90-day half-life is
     * about 2^-222. The other is a set of embeddings that cancel out. In both
     * cases normalising would divide by something indistinguishable from
     * zero and produce infinities or NaNs, which would then travel into every
     * similarity score the profile touches and be very hard to trace back.
     */
    private static final double MINIMUM_NORM = 1e-12;

    private static final double SECONDS_PER_DAY = 86_400.0;

    private final ProfileWeights weights;

    public ProfileCalculator(ProfileWeights weights) {
        this.weights = weights;
    }

    /**
     * The weighted, time-decayed, L2-normalised mean of the embeddings of the
     * products this customer interacted with.
     *
     * Empty when there is no usable profile at all, rather than a vector of
     * zeros or one full of infinities.
     */
    public Optional<float[]> compute(List<CustomerInteraction> interactions,
                                     ProductVectors vectors, Instant now) {
        int dimensions = vectors.dimensions();
        double[] sum = new double[dimensions];
        boolean contributed = false;

        for (CustomerInteraction interaction : inFixedOrder(interactions)) {
            Optional<float[]> vector = vectors.vectorFor(interaction.productId());
            if (vector.isEmpty()) {
                // An interaction with a product the catalogue no longer holds.
                // It contributes nothing rather than failing the calculation:
                // a customer should not lose their profile because one product
                // was withdrawn.
                continue;
            }
            double weight = weightOf(interaction, now);
            if (weight <= 0.0) {
                continue;
            }
            float[] embedding = vector.get();
            for (int d = 0; d < dimensions; d++) {
                sum[d] += weight * embedding[d];
            }
            contributed = true;
        }

        if (!contributed) {
            return Optional.empty();
        }

        double norm = 0.0;
        for (double value : sum) {
            norm += value * value;
        }
        norm = Math.sqrt(norm);
        if (!(norm > MINIMUM_NORM)) {
            return Optional.empty();
        }

        float[] profile = new float[dimensions];
        for (int d = 0; d < dimensions; d++) {
            profile[d] = (float) (sum[d] / norm);
        }
        return Optional.of(profile);
    }

    /**
     * Floating-point addition is not associative, so the same interactions
     * summed in a different order can give a different vector. With a profile
     * recomputed on every interaction, that would show up as a profile
     * drifting for no reason. Sorting first makes the result a function of the
     * set rather than of the order it arrived in.
     */
    private static List<CustomerInteraction> inFixedOrder(
            List<CustomerInteraction> interactions) {
        return interactions.stream()
                .sorted(Comparator.comparing(CustomerInteraction::occurredAt)
                        .thenComparing(CustomerInteraction::productId)
                        .thenComparing(interaction -> interaction.kind().name()))
                .toList();
    }

    private double weightOf(CustomerInteraction interaction, Instant now) {
        double ageDays = Duration.between(interaction.occurredAt(), now).toSeconds()
                / SECONDS_PER_DAY;
        // Clamped at zero. An interaction dated in the future — clock skew
        // between the importer and the database — would otherwise raise 0.5 to
        // a negative power and count for more than one happening now.
        double decay = Math.pow(0.5, Math.max(ageDays, 0.0) / weights.halfLifeDays());
        return weights.weightFor(interaction.kind()) * decay;
    }
}
