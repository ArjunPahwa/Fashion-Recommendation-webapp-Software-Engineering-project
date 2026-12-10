package com.example.softwareproject.explanation;

import com.example.softwareproject.catalog.ProductResponse;

import java.util.List;

/** Builds evidence: section 3, as amended in section 11.4. */
public final class EvidenceBuilder {

    /**
     * @param recommended the products to explain, in rank order
     * @param purchases   the product of each of the customer's purchases, one
     *                    entry per purchase, so a product bought twice is here twice
     */
    public static List<Evidence> build(List<ProductResponse> recommended, List<ProductResponse> purchases) {
        throw new UnsupportedOperationException("not implemented");
    }

    private EvidenceBuilder() {
    }
}
