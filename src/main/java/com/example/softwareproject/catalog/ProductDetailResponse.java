package com.example.softwareproject.catalog;

/** One product, with the free text a listing leaves out. */
public record ProductDetailResponse(
        String id,
        String name,
        String productType,
        String productGroup,
        String colourGroup,
        String department,
        String detailDescription,
        boolean available,
        int purchaseCount) {

    static ProductDetailResponse from(Product product) {
        return new ProductDetailResponse(
                product.getId(), product.getName(), product.getProductType(),
                product.getProductGroup(), product.getColourGroup(),
                product.getDepartment(), product.getDetailDescription(),
                product.isAvailable(), product.getPurchaseCount());
    }
}
