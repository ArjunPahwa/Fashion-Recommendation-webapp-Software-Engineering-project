package com.example.softwareproject.explanation;

import java.util.List;
import java.util.Map;

/**
 * What is true about one recommended product for one customer: its attribute
 * values, and how many of the customer's purchases carried each value.
 * explanation-validator.md section 3, and the only source of truth the
 * validator accepts.
 *
 * Every attribute present in {@code attributes} has a count, and zero is a
 * count. An attribute the product does not have is absent from both maps.
 */
public record Evidence(
        String productId,
        Map<String, String> attributes,
        Map<String, Integer> counts) {

    /** The attributes evidence is built over, in prompt order. */
    public static final List<String> ATTRIBUTES =
            List.of("product_type", "colour_group", "product_group", "department");
}
