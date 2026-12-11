package com.example.softwareproject.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * A product in the catalogue.
 *
 * The id is the dataset's zero-padded 10-character article id and is stored as
 * text. Read as a number anywhere along the way, 0108775015 becomes 108775015
 * and no vector, popularity figure or recommendation ever matches it again —
 * which surfaces as an empty result rather than as an error.
 *
 * The attribute columns are nullable in the schema because the dataset is
 * allowed to have gaps, even though the 4,982 products actually imported have
 * none. The policy engine evaluates a condition on a null attribute as false
 * rather than throwing, so a gap weakens a rule instead of failing a request.
 */
@Entity
@Table(name = "product")
public class Product {

    @Id
    private String id;

    @Column(nullable = false)
    private String name;

    @Column(name = "product_type")
    private String productType;

    @Column(name = "product_group")
    private String productGroup;

    @Column(name = "colour_group")
    private String colourGroup;

    private String department;

    /** Ladieswear, Menswear, Divided, Baby/Children or Sport, from the dataset. */
    @Column(name = "index_group")
    private String indexGroup;

    @Column(name = "detail_description")
    private String detailDescription;

    @Column(nullable = false)
    private boolean available;

    /**
     * Purchases of this product across the whole dataset, not across the rows
     * this application holds. See migration V2 for why it is a column rather
     * than a count over the interaction table.
     */
    @Column(name = "purchase_count", nullable = false)
    private int purchaseCount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Product() {
    }

    Product(String id, String name) {
        this.id = id;
        this.name = name;
        this.available = true;
        this.createdAt = Instant.now();
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getProductType() {
        return productType;
    }

    public String getProductGroup() {
        return productGroup;
    }

    public String getColourGroup() {
        return colourGroup;
    }

    public String getDepartment() {
        return department;
    }

    public String getIndexGroup() {
        return indexGroup;
    }

    public String getDetailDescription() {
        return detailDescription;
    }

    public boolean isAvailable() {
        return available;
    }

    public int getPurchaseCount() {
        return purchaseCount;
    }

    void setName(String name) {
        this.name = name;
    }

    void setProductType(String productType) {
        this.productType = productType;
    }

    void setProductGroup(String productGroup) {
        this.productGroup = productGroup;
    }

    void setColourGroup(String colourGroup) {
        this.colourGroup = colourGroup;
    }

    void setDepartment(String department) {
        this.department = department;
    }

    void setIndexGroup(String indexGroup) {
        this.indexGroup = indexGroup;
    }

    void setDetailDescription(String detailDescription) {
        this.detailDescription = detailDescription;
    }

    void setPurchaseCount(int purchaseCount) {
        this.purchaseCount = purchaseCount;
    }

    void setAvailable(boolean available) {
        this.available = available;
    }
}
