package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.catalog.ProductResponse;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Chooses the products shown during onboarding: a spread across product
 * groups, in a fixed order so that two requests return the same thing.
 */
@Service
public class OnboardingSampler {

    private final CatalogQueries catalogue;

    OnboardingSampler(CatalogQueries catalogue) {
        this.catalogue = catalogue;
    }

    public List<ProductResponse> sample() {
        return catalogue.oneProductPerGroup();
    }
}
