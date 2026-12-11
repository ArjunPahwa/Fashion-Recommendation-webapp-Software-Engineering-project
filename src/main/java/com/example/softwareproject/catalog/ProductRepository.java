package com.example.softwareproject.catalog;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, String> {

    Page<Product> findByProductGroup(String productGroup, Pageable pageable);

    Page<Product> findByIndexGroup(String indexGroup, Pageable pageable);

    Page<Product> findByProductGroupAndIndexGroup(String productGroup, String indexGroup, Pageable pageable);

    /**
     * One product from each product group.
     *
     * DISTINCT ON is PostgreSQL's, and the project is committed to PostgreSQL
     * — Flyway migrations, jsonb and REAL[] all are. Expressing this in JPQL
     * would mean a correlated subquery or fetching the catalogue and grouping
     * in memory, both worse than one index-ordered scan.
     *
     * The ORDER BY is what makes it deterministic: without it, "the first of
     * each group" is whichever row PostgreSQL happened to reach first.
     */
    @Query(value = """
            SELECT DISTINCT ON (product_group) *
            FROM product
            WHERE product_group IS NOT NULL AND available
            ORDER BY product_group ASC, id ASC
            """, nativeQuery = true)
    List<Product> oneProductPerGroup();

    /** As oneProductPerGroup, within one index group (increment 9). */
    @Query(value = """
            SELECT DISTINCT ON (product_group) *
            FROM product
            WHERE product_group IS NOT NULL AND available AND index_group = :indexGroup
            ORDER BY product_group ASC, id ASC
            """, nativeQuery = true)
    List<Product> oneProductPerGroupIn(String indexGroup);

    /**
     * The most purchased products, most first.
     *
     * No availability filter. Proposal section 5.1 makes "never recommend an
     * unavailable item" a hard constraint, which means a policy; filtering
     * here would move that decision out of the engine and make it
     * unchangeable without a deployment.
     *
     * The id is the tie-break, and migration V2's index is ordered the same
     * way, so equal purchase counts come back in a fixed order rather than
     * whichever one the query plan reached first.
     */
    @Query(value = """
            SELECT * FROM product
            ORDER BY purchase_count DESC, id ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<Product> mostPurchased(@Param("limit") int limit);
}
