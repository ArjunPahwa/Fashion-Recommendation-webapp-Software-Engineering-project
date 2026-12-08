package com.example.softwareproject.customer;

/**
 * What a customer did with a product.
 *
 * The four values match the CHECK constraint on interaction.kind in migration
 * V1 and the four kinds named in proposal section 3. Each carries a weight in
 * the profile calculation; see ProfileWeights.
 */
public enum InteractionKind {
    VIEW,
    LIKE,
    WISHLIST,
    PURCHASE
}
