package com.example.softwareproject.explanation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.example.softwareproject.explanation.Fixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Section 12.1: the server, not the model, writes every value and count. */
class ExplanationRendererTest {

    @Test
    @DisplayName("Values and counts come from the evidence")
    void rendersFromEvidence() {
        assertEquals("Previous purchases recorded: 53 in Black and 12 in Garment Upper body.",
                ExplanationRenderer.render("Previous purchases recorded: {colour_group.count} in {colour_group} "
                        + "and {product_group.count} in {product_group}.", top()));
    }

    @Test
    @DisplayName("Text without placeholders is returned unchanged")
    void plainText() {
        assertEquals("A vest top.", ExplanationRenderer.render("A vest top.", top()));
    }

    @Test
    @DisplayName("A placeholder the evidence cannot fill is a programming error, not output")
    void unfillable() {
        // Only validated text is rendered, and rules 2 and 7 reject this; a
        // call that reaches here anyway must fail loudly rather than print
        // a literal brace or "null" to a customer.
        Evidence partial = new Evidence(TOP, Map.of("product_type", "Vest top"), Map.of("product_type", 1));
        assertThrows(IllegalArgumentException.class,
                () -> ExplanationRenderer.render("In {colour_group}.", partial));
    }
}
