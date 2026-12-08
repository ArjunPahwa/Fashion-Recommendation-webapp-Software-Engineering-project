package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.ProductResponse;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Chooses the products shown during onboarding: a spread across product
 * groups, in a fixed order so two requests return the same thing.
 */
@Service
public class OnboardingSampler {

    /** How many products are taken from each product group. */
    static final int PER_GROUP = 1;

    public List<ProductResponse> sample() {
        throw new UnsupportedOperationException("not implemented yet");
    }
}
