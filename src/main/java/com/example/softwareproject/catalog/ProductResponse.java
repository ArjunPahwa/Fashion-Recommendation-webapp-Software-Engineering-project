package com.example.softwareproject.catalog;

/**
 * A product in a catalogue listing.
 *
 * Deliberately without detailDescription: it is free text, often several
 * sentences, and a page of 100 would carry a great deal of it for a view that
 * shows a grid of names. ProductDetailResponse carries it for the one product
 * a customer actually opens.
 */
public record ProductResponse(
        String id,
        String name,
        String productType,
        String productGroup,
        String colourGroup,
        String department,
        String indexGroup,
        boolean available,
        int purchaseCount) {

    static ProductResponse from(Product product) {
        return new ProductResponse(
                product.getId(), product.getName(), product.getProductType(),
                product.getProductGroup(), product.getColourGroup(),
                product.getDepartment(), product.getIndexGroup(), product.isAvailable(),
                product.getPurchaseCount());
    }
}
