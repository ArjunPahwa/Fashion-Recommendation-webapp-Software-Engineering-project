package com.example.softwareproject.explanation;

import java.util.ArrayList;
import java.util.List;

/**
 * The deterministic fallback of section 5.1, built by string construction
 * from evidence so that it passes the validator by construction.
 *
 * A zero count is stated in words and carries no claim (section 11.2), so a
 * template never names a numeral that is not a claimed count, and never makes
 * a zero claim that rule 5 would have to judge.
 */
public final class ExplanationTemplate {

    public static GeneratedExplanation from(Evidence evidence, int rank) {
        String type = evidence.attributes().get("product_type");
        String colour = evidence.attributes().get("colour_group");
        String group = evidence.attributes().get("product_group");

        String first = (type == null ? "This item" : type) + (colour == null ? "" : " in " + colour) + ".";

        List<Claim> claims = new ArrayList<>();
        List<String> bought = new ArrayList<>();
        List<String> absent = new ArrayList<>();
        clause(evidence, "colour_group", colour, "in this colour", claims, bought, absent);
        clause(evidence, "product_group", group, "in this product group", claims, bought, absent);

        String second;
        if (bought.isEmpty() && absent.isEmpty()) {
            second = null;
        } else if (absent.isEmpty()) {
            second = "The customer previously purchased " + String.join(" and ", bought) + ".";
        } else if (bought.isEmpty()) {
            second = "The customer has no previous purchases recorded " + String.join(" or ", absent) + ".";
        } else {
            second = "The customer previously purchased " + String.join(" and ", bought)
                    + ", and has no previous purchases recorded " + String.join(" or ", absent) + ".";
        }
        String text = second == null ? first : first + " " + second;
        return new GeneratedExplanation(evidence.productId(), rank, text, List.copyOf(claims));
    }

    private static void clause(Evidence evidence, String attribute, String value, String phrase,
                               List<Claim> claims, List<String> bought, List<String> absent) {
        if (value == null) {
            return;
        }
        int count = evidence.counts().get(attribute);
        if (count == 0) {
            absent.add(phrase);
        } else {
            bought.add(count + (count == 1 ? " item " : " items ") + phrase);
            claims.add(new Claim(attribute, value, count));
        }
    }

    private ExplanationTemplate() {
    }
}
