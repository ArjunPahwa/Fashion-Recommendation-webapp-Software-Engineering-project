package com.example.softwareproject.customer;

/**
 * The answers to "what are you shopping for?": the H&M dataset's five index
 * groups, exactly as articles.csv spells them, so that a policy can compare
 * user.shopping_for with product.index_group directly.
 *
 * Deliberately not gender. The dataset has no gender, and these groups are
 * accurate to it without storing a protected characteristic. The same list is
 * the CHECK constraint in V11.
 */
final class ShoppingFor {

    static final String PATTERN = "Ladieswear|Menswear|Divided|Baby/Children|Sport";

    static final String MESSAGE =
            "must be one of Ladieswear, Menswear, Divided, Baby/Children or Sport";

    private ShoppingFor() {
    }
}
