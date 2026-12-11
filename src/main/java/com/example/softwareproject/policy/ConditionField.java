package com.example.softwareproject.policy;

/**
 * The closed field registry.
 *
 * Adding a field is a code change plus a test, never configuration. This is
 * the boundary that keeps policy evaluation safe: a policy can only name a
 * field that already exists here.
 */
public enum ConditionField {

    USER_INTERACTION_COUNT("user.interaction_count", Namespace.USER, FieldType.NUMBER),
    USER_DAYS_SINCE_LAST_PURCHASE("user.days_since_last_purchase", Namespace.USER, FieldType.NUMBER),
    USER_TOP_PRODUCT_GROUP("user.top_product_group", Namespace.USER, FieldType.STRING),
    USER_IS_NEW("user.is_new", Namespace.USER, FieldType.BOOLEAN),
    // Stated during onboarding, as distinct from the four above, which are
    // derived from behaviour. STRING rather than ENUM: the values come from
    // the catalogue's own colour and product group vocabulary, which the
    // dataset defines and which an enum here would duplicate and then drift
    // from.
    USER_PREFERRED_COLOUR("user.preferred_colour", Namespace.USER, FieldType.STRING),
    USER_PREFERRED_PRODUCT_GROUP(
            "user.preferred_product_group", Namespace.USER, FieldType.STRING),
    // Increment 9. What the customer said they shop for: one of the dataset's
    // five index groups, compared with product.index_group. Not gender: the
    // dataset has none, and these groups are accurate to it.
    USER_SHOPPING_FOR("user.shopping_for", Namespace.USER, FieldType.STRING),
    // Stated, optional, 16 to 120. Readable by a policy; not a filter.
    USER_AGE("user.age", Namespace.USER, FieldType.NUMBER),

    CONTEXT_SEASON("context.season", Namespace.CONTEXT, FieldType.STRING),
    CONTEXT_REQUEST_TYPE("context.request_type", Namespace.CONTEXT, FieldType.STRING),

    PRODUCT_TYPE("product.product_type", Namespace.PRODUCT, FieldType.STRING),
    PRODUCT_GROUP("product.product_group", Namespace.PRODUCT, FieldType.STRING),
    PRODUCT_COLOUR_GROUP("product.colour_group", Namespace.PRODUCT, FieldType.STRING),
    PRODUCT_DEPARTMENT("product.department", Namespace.PRODUCT, FieldType.STRING),
    // Ladieswear, Menswear, Divided, Baby/Children or Sport (increment 9).
    PRODUCT_INDEX_GROUP("product.index_group", Namespace.PRODUCT, FieldType.STRING),
    PRODUCT_AVAILABLE("product.available", Namespace.PRODUCT, FieldType.BOOLEAN),
    PRODUCT_PURCHASED_BY_USER("product.purchased_by_user", Namespace.PRODUCT, FieldType.BOOLEAN),
    PRODUCT_IN_WISHLIST("product.in_wishlist", Namespace.PRODUCT, FieldType.BOOLEAN),

    CANDIDATE_SOURCE("candidate.source", Namespace.CANDIDATE, FieldType.STRING),
    CANDIDATE_SOURCE_RANK("candidate.source_rank", Namespace.CANDIDATE, FieldType.NUMBER),
    CANDIDATE_SOURCE_SCORE("candidate.source_score", Namespace.CANDIDATE, FieldType.NUMBER);

    private final String wireName;
    private final Namespace namespace;
    private final FieldType fieldType;

    ConditionField(String wireName, Namespace namespace, FieldType fieldType) {
        this.wireName = wireName;
        this.namespace = namespace;
        this.fieldType = fieldType;
    }

    public String wireName() {
        return wireName;
    }

    public Namespace namespace() {
        return namespace;
    }

    public FieldType fieldType() {
        return fieldType;
    }

    public enum FieldType {
        STRING, NUMBER, BOOLEAN
    }

    /**
     * Which part of the evaluation a field reads from. Declared rather than
     * parsed out of the wire name, so the scope rules in PolicyValidator do
     * not depend on a naming convention holding.
     */
    public enum Namespace {
        USER, CONTEXT, PRODUCT, CANDIDATE
    }
}
