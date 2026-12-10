package com.example.softwareproject.explanation;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The prompts of section 5.
 *
 * The prompt asks; the validator decides. Nothing here is trusted to have
 * worked: every instruction below that matters is also a rule the output is
 * checked against.
 */
public final class PromptBuilder {

    /** Part of the cache key: a change to the prompt must not serve old output. */
    public static final String PROMPT_VERSION = "v2";

    private static final String INSTRUCTIONS = """
            You write short explanations of why fashion products were recommended to a customer.
            Use only the evidence below. For each product, the evidence lists its attributes, and for
            each one whether the customer has bought items with that value before.

            You never write a number or an attribute value yourself. You write placeholders, and the
            exact values and counts are filled in afterwards:
            - {colour_group} is replaced by the product's colour, {colour_group.count} by how many of
              the customer's purchases had that colour. The same works for product_type, product_group
              and department.
            - Example: "Previous purchases recorded: {colour_group.count} in {colour_group}."

            Rules:
            - One or two sentences per product.
            - Never write digits or amount words (one, two, twice, several, a few, many, and so on).
              Only a {attribute.count} placeholder may state an amount.
            - Put each {attribute.count} in the same sentence as its {attribute}.
            - Where the evidence says "no purchases", never use {attribute.count} for it. If you
              mention {attribute}, say in the same sentence that there are no previous purchases.
            - Purchase counts describe behaviour, not taste. Never use the words preference, preferred,
              prefers, favourite, favorite, loves, likes or enjoys.
            - Only use the attributes listed for that product.

            Answer with JSON only, in exactly this shape:
            {"explanations":[{"productId":"...","rank":1,"text":"..."}]}
            """;

    public static String initial(List<Evidence> evidence) {
        return INSTRUCTIONS + "\nEvidence:\n" + evidenceBlock(evidence);
    }

    /** For the failures only, with each violation named and the evidence restated. */
    public static String retry(List<Evidence> evidence, Map<String, List<Violation>> violations) {
        StringBuilder prompt = new StringBuilder(INSTRUCTIONS);
        prompt.append("\nYour previous answer for these products was rejected:\n");
        for (Evidence item : evidence) {
            for (Violation violation : violations.getOrDefault(item.productId(), List.of())) {
                prompt.append("- product ").append(item.productId()).append(": ")
                        .append(violation.detail()).append('\n');
            }
        }
        prompt.append("\nWrite them again from this evidence:\n").append(evidenceBlock(evidence));
        return prompt.toString();
    }

    private static String evidenceBlock(List<Evidence> evidence) {
        StringBuilder block = new StringBuilder();
        int rank = 1;
        for (Evidence item : evidence) {
            block.append("product ").append(item.productId()).append(" (rank ").append(rank++).append(")\n");
            for (String attribute : Evidence.ATTRIBUTES) {
                if (item.attributes().containsKey(attribute)) {
                    block.append("  {").append(attribute).append("} = \"")
                            .append(item.attributes().get(attribute)).append("\", ")
                            .append(item.counts().get(attribute) == 0 ? "no purchases"
                                    : "has purchases: use {" + attribute + ".count}")
                            .append('\n');
                }
            }
        }
        return block.toString();
    }

    /** A canonical form of the evidence, for the cache key. */
    static String canonical(Evidence evidence) {
        return evidence.productId() + new TreeMap<>(evidence.attributes()) + new TreeMap<>(evidence.counts());
    }

    private PromptBuilder() {
    }
}
