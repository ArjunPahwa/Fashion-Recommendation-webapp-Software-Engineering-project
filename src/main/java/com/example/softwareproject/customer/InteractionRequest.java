package com.example.softwareproject.customer;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * A customer viewing, liking, wishlisting or buying a product.
 *
 * The kind is the enum, so an unrecognised value is refused by the request
 * mapper rather than reaching the profile calculation.
 */
public record InteractionRequest(
        @NotBlank String productId,
        @NotNull InteractionKind kind) {
}
