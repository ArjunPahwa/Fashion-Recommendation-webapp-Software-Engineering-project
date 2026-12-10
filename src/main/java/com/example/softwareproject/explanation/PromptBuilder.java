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
    public static final String PROMPT_VERSION = "v1";

    private static final String INSTRUCTIONS = """
            You write short explanations of why fashion products were recommended to a customer.
            Use only the evidence below. For each product, the evidence gives its attribute values and
            how many of the customer's previous purchases carried each value. Counts are exact.

            Rules:
            - One or two sentences per product.
            - Every factual statement about the customer's purchases must appear in "claims" with the
              attribute, the value exactly as given, and the count exactly as given.
            - Do not write any number other than a count you claim. No sizes, prices or codes.
            - A count of zero means no previous purchases: say so in words, never as the numeral 0.
            - Purchase counts describe behaviour, not taste. Never use the words preference, preferred,
              prefers, favourite, favorite, loves, likes or enjoys.
            - Only claim the attributes listed in the evidence.

            Answer with JSON only, in exactly this shape:
            {"explanations":[{"productId":"...","rank":1,"text":"...",
              "claims":[{"attribute":"colour_group","value":"...","count":0}]}]}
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
                    block.append("  ").append(attribute).append(" = \"")
                            .append(item.attributes().get(attribute)).append("\", purchased ")
                            .append(item.counts().get(attribute)).append(" times\n");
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
