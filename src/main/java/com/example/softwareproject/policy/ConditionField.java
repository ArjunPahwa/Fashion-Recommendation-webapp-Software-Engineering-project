package com.example.softwareproject.policy;

/**
 * The closed field registry.
 *
 * Adding a field is a code change plus a test, never configuration. This is
 * the boundary that keeps policy evaluation safe: a policy can only name a
 * field that already exists here.
 */
public enum ConditionField {

    USER_INTERACTION_COUNT("user.interaction_count", FieldType.NUMBER),
    USER_DAYS_SINCE_LAST_PURCHASE("user.days_since_last_purchase", FieldType.NUMBER),
    USER_TOP_PRODUCT_GROUP("user.top_product_group", FieldType.STRING),
    USER_IS_NEW("user.is_new", FieldType.BOOLEAN),

    CONTEXT_SEASON("context.season", FieldType.STRING),
    CONTEXT_REQUEST_TYPE("context.request_type", FieldType.STRING),

    PRODUCT_TYPE("product.product_type", FieldType.STRING),
    PRODUCT_GROUP("product.product_group", FieldType.STRING),
    PRODUCT_COLOUR_GROUP("product.colour_group", FieldType.STRING),
    PRODUCT_DEPARTMENT("product.department", FieldType.STRING),
    PRODUCT_AVAILABLE("product.available", FieldType.BOOLEAN),
    PRODUCT_PURCHASED_BY_USER("product.purchased_by_user", FieldType.BOOLEAN),
    PRODUCT_IN_WISHLIST("product.in_wishlist", FieldType.BOOLEAN),

    CANDIDATE_SOURCE("candidate.source", FieldType.STRING),
    CANDIDATE_SOURCE_RANK("candidate.source_rank", FieldType.NUMBER),
    CANDIDATE_SOURCE_SCORE("candidate.source_score", FieldType.NUMBER);

    private final String wireName;
    private final FieldType fieldType;

    ConditionField(String wireName, FieldType fieldType) {
        this.wireName = wireName;
        this.fieldType = fieldType;
    }

    public String wireName() {
        return wireName;
    }

    public FieldType fieldType() {
        return fieldType;
    }

    public enum FieldType {
        STRING, NUMBER, BOOLEAN
    }
}
