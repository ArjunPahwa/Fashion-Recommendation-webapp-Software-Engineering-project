package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.ProductVectors;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Builds a customer's profile vector from what they have done.
 *
 * Plain arithmetic with no Spring and no database, so it can be tested
 * directly. Story S-27.
 */
public class ProfileCalculator {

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
        throw new UnsupportedOperationException("not implemented yet");
    }
}
