package com.example.softwareproject.explanation;

/** An explanation that may be shown: validated, or built from the template. */
public record Explanation(String productId, String text, Source source, int attempts) {

    public enum Source {
        GENERATED, TEMPLATE
    }
}
