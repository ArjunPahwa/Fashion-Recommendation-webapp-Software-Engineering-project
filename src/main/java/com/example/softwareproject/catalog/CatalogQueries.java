package com.example.softwareproject.catalog;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The catalogue's published read surface for other packages.
 *
 * CLAUDE.md section 2 forbids reaching into another package's internals, so
 * ProductRepository stays inside catalog and this is what customer and
 * onboarding talk to. Without it, every package that needs a product name
 * would hold its own repository and the catalogue would have no boundary at
 * all.
 */
@Service
public class CatalogQueries {

    private final ProductRepository repository;

    CatalogQueries(ProductRepository repository) {
        this.repository = repository;
    }

    public boolean exists(String productId) {
        return repository.existsById(productId);
    }

    /**
     * Products by id, in the order the ids were given.
     *
     * Callers care about their own ordering — a wishlist is newest first —
     * and a database IN clause returns rows in whatever order it likes.
     */
    @Transactional(readOnly = true)
    public List<ProductResponse> byIds(List<String> productIds) {
        Map<String, Product> found = repository.findAllById(productIds).stream()
                .collect(LinkedHashMap::new,
                        (map, product) -> map.put(product.getId(), product),
                        Map::putAll);
        return productIds.stream()
                .map(found::get)
                .filter(product -> product != null)
                .map(ProductResponse::from)
                .toList();
    }

    /**
     * The most purchased products, most first, with their counts.
     *
     * A record of its own rather than ProductResponse: that is the shape of
     * an HTTP response and this is an internal query result. The rule in
     * CLAUDE.md section 2b runs in both directions.
     */
    @Transactional(readOnly = true)
    public List<PopularProduct> mostPurchased(int limit) {
        return repository.mostPurchased(limit).stream()
                .map(product -> new PopularProduct(product.getId(), product.getPurchaseCount()))
                .toList();
    }

    /** A product and how often it was bought across the whole dataset. */
    public record PopularProduct(String id, int purchaseCount) {
    }

    /**
     * One product from each product group, lowest id first within a group and
     * groups in alphabetical order.
     *
     * Fully determined by the catalogue's contents, so two requests return the
     * same list and a demonstration does not reshuffle under the person
     * giving it.
     */
    @Transactional(readOnly = true)
    public List<ProductResponse> oneProductPerGroup() {
        return repository.oneProductPerGroup().stream()
                .map(ProductResponse::from)
                .toList();
    }

    public List<ProductResponse> oneProductPerGroupIn(String indexGroup) {
        return repository.oneProductPerGroupIn(indexGroup).stream()
                .map(ProductResponse::from)
                .toList();
    }
}
