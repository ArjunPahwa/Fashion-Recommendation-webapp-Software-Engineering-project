package com.example.softwareproject.explanation;

import java.util.ArrayList;
import java.util.List;

/**
 * The deterministic fallback of section 5.1, in the placeholder form of
 * section 12.3: it goes through the same validator and the same renderer as
 * model output, so "valid by construction" is something the tests check.
 *
 * A zero count is never filled in: it is stated in words, and a value with a
 * zero count appears only in a sentence that says so (rule 5). Counts are
 * written as "53 in Black", which reads correctly for a count of one too.
 */
public final class ExplanationTemplate {

    /** The attributes the purchase sentence covers, in order. */
    private static final List<String> COVERED = List.of("colour_group", "product_group");

    public static GeneratedExplanation from(Evidence evidence, int rank) {
        String first = description(evidence);

        List<String> bought = new ArrayList<>();
        List<String> absent = new ArrayList<>();
        for (String attribute : COVERED) {
            if (!evidence.attributes().containsKey(attribute)) {
                continue;
            }
            if (evidence.counts().get(attribute) == 0) {
                absent.add("{" + attribute + "}");
            } else {
                bought.add("{" + attribute + ".count} in {" + attribute + "}");
            }
        }

        String second;
        if (bought.isEmpty() && absent.isEmpty()) {
            second = null;
        } else if (absent.isEmpty()) {
            second = "Previous purchases recorded: " + String.join(" and ", bought) + ".";
        } else if (bought.isEmpty()) {
            second = "No previous purchases recorded in " + String.join(" or ", absent) + ".";
        } else {
            second = "Previous purchases recorded: " + String.join(" and ", bought)
                    + ", and no previous purchases recorded in " + String.join(" or ", absent) + ".";
        }
        return new GeneratedExplanation(evidence.productId(), rank, second == null ? first : first + " " + second);
    }

    /**
     * The product, named only by values with purchases behind them: a
     * zero-count value would need an acknowledgement in this sentence too.
     */
    private static String description(Evidence evidence) {
        boolean type = hasPurchases(evidence, "product_type");
        boolean colour = hasPurchases(evidence, "colour_group");
        if (type && colour) {
            return "{product_type} in {colour_group}.";
        }
        if (type) {
            return "{product_type}.";
        }
        if (colour) {
            return "An item in {colour_group}.";
        }
        return "This item was recommended.";
    }

    private static boolean hasPurchases(Evidence evidence, String attribute) {
        return evidence.attributes().containsKey(attribute) && evidence.counts().get(attribute) > 0;
    }

    private ExplanationTemplate() {
    }
}
