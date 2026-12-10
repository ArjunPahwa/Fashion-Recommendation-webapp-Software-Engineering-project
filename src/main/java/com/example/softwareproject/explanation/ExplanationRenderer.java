package com.example.softwareproject.explanation;

import java.util.regex.Matcher;

/**
 * Fills a validated explanation's placeholders from the evidence: section
 * 12.1. The model never writes a number or an evidence value; this class
 * does, from the same evidence the validator checked against.
 */
public final class ExplanationRenderer {

    /**
     * @throws IllegalArgumentException if a placeholder cannot be filled. Only
     *         validated text reaches here, so that is a programming error, and
     *         it must not print a brace or "null" to a customer.
     */
    public static String render(String text, Evidence evidence) {
        Matcher placeholders = ExplanationValidator.PLACEHOLDER.matcher(text);
        StringBuilder rendered = new StringBuilder();
        while (placeholders.find()) {
            String inside = placeholders.group(1);
            String attribute = ExplanationValidator.attributeOf(inside);
            if (attribute == null || !evidence.attributes().containsKey(attribute)) {
                throw new IllegalArgumentException("{" + inside + "} cannot be filled for product "
                        + evidence.productId());
            }
            String value = inside.equals(attribute)
                    ? evidence.attributes().get(attribute)
                    : Integer.toString(evidence.counts().get(attribute));
            placeholders.appendReplacement(rendered, Matcher.quoteReplacement(value));
        }
        placeholders.appendTail(rendered);
        return rendered.toString();
    }

    private ExplanationRenderer() {
    }
}
