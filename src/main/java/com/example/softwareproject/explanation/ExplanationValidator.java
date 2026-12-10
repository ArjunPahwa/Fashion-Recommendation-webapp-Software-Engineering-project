package com.example.softwareproject.explanation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The eight rules of explanation-validator.md section 12.2, which replaced
 * section 4's after defect 21.
 *
 * The model writes placeholders, never numbers or evidence values, and the
 * server fills them in after validation. So every rule here reads the text as
 * the model wrote it: it compares strings, and none interprets what a
 * sentence means, which is what makes the result reproducible. Where a rule
 * cannot be decided mechanically it errs towards rejection, because a spurious
 * template costs little and a fabricated count shown to a customer is the
 * failure this exists to prevent (section 10).
 *
 * Plain Java, no Spring: the deciding class must be testable without a
 * context (CLAUDE.md section 2).
 */
public final class ExplanationValidator {

    /** Rule 4. Matched as word prefixes, so "preferences" is caught by "preference". */
    static final List<String> FORBIDDEN = List.of(
            "preference", "preferred", "prefers", "favourite", "favorite", "loves", "likes", "enjoys");

    /**
     * Rule 3: words that state an amount. Only a placeholder may state one,
     * so the vague amounts are here too, by the author's decision: "many"
     * is a quantity the database did not supply (section 12.2).
     */
    static final List<String> QUANTITY_WORDS = List.of(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
            "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen",
            "nineteen", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety",
            "hundred", "thousand", "once", "twice", "thrice", "dozen",
            "several", "few", "many", "multiple", "numerous");

    /** Rule 5: the phrases that acknowledge a zero, matched case-insensitively (section 11.2). */
    static final List<String> ACKNOWLEDGEMENTS = List.of(
            "no previous purchase", "no prior purchase", "no purchases", "no recorded purchase",
            "not previously purchased", "not purchased", "never purchased",
            "has not bought", "hasn't bought", "not bought");

    static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]*)}");
    private static final String COUNT = ".count";

    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern QUANTITY = Pattern.compile(
            "\\b(" + String.join("|", QUANTITY_WORDS) + ")s?\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?])\\s+");
    private static final Pattern FORBIDDEN_WORD = Pattern.compile(
            "\\b(" + String.join("|", FORBIDDEN) + ")\\w*", Pattern.CASE_INSENSITIVE);

    /**
     * @param evidence the recommendation set, keyed by product id
     * @return every rule broken; empty means valid
     */
    public List<Violation> validate(GeneratedExplanation explanation, Map<String, Evidence> evidence) {
        List<Violation> violations = new ArrayList<>();
        String text = explanation.text() == null ? "" : explanation.text();

        // Rule 1. Without the product's evidence, rules 5 and 7 have nothing
        // to compare against, so they are not run.
        Evidence facts = evidence.get(explanation.productId());
        if (facts == null) {
            violations.add(new Violation(1,
                    "product " + explanation.productId() + " was not among the recommended products"));
        }

        List<String> attributesUsed = checkPlaceholders(text, facts, violations);
        if (facts != null) {
            checkZeros(text, facts, attributesUsed, violations);
        }
        checkAmounts(text, violations);
        checkVocabulary(text, violations);
        checkLength(text, violations);
        checkBinding(text, violations);
        return violations;
    }

    /**
     * Rules 2 and 7: every placeholder is one of the eight forms, and names
     * an attribute this product's evidence holds.
     *
     * @return the attributes named by well-formed placeholders
     */
    private static List<String> checkPlaceholders(String text, Evidence facts, List<Violation> violations) {
        List<String> used = new ArrayList<>();
        Matcher placeholders = PLACEHOLDER.matcher(text);
        while (placeholders.find()) {
            String attribute = attributeOf(placeholders.group(1));
            if (attribute == null) {
                violations.add(new Violation(2, "{" + placeholders.group(1) + "} is not a placeholder; use "
                        + "{attribute} or {attribute.count}, where attribute is one of " + Evidence.ATTRIBUTES));
            } else if (facts != null && !facts.attributes().containsKey(attribute)) {
                violations.add(new Violation(7, "{" + placeholders.group(1)
                        + "} names " + attribute + ", which is not in the evidence for this product"));
            } else {
                used.add(attribute);
            }
        }
        return used;
    }

    /** Rule 3: no digit and no quantity word outside a placeholder. */
    private static void checkAmounts(String text, List<Violation> violations) {
        String written = PLACEHOLDER.matcher(text).replaceAll(" ");
        Matcher digits = DIGITS.matcher(written);
        while (digits.find()) {
            violations.add(new Violation(3, "the text contains " + digits.group()
                    + "; never write a number, use {attribute.count} and the count is filled in"));
        }
        Matcher words = QUANTITY.matcher(written);
        while (words.find()) {
            violations.add(new Violation(3, "the text says \"" + words.group()
                    + "\", which states an amount; only {attribute.count} may state one"));
        }
    }

    /** Rule 4. */
    private static void checkVocabulary(String text, List<Violation> violations) {
        Matcher forbidden = FORBIDDEN_WORD.matcher(text);
        while (forbidden.find()) {
            violations.add(new Violation(4, "the text uses \"" + forbidden.group()
                    + "\"; purchase frequency is behaviour, not preference"));
        }
    }

    /**
     * Rule 5: a zero count is never filled in as a number, and every sentence
     * naming a zero-count value acknowledges the absence in words.
     */
    private static void checkZeros(String text, Evidence facts, List<String> used, List<Violation> violations) {
        for (String attribute : used.stream().distinct().toList()) {
            if (facts.counts().getOrDefault(attribute, 0) != 0) {
                continue;
            }
            if (text.contains("{" + attribute + COUNT + "}")) {
                violations.add(new Violation(5, "{" + attribute + COUNT + "} is zero for this product; "
                        + "state that there are no previous purchases in words instead"));
            }
            for (String sentence : sentences(text)) {
                String lower = sentence.toLowerCase(Locale.ROOT);
                if (sentence.contains("{" + attribute + "}") && ACKNOWLEDGEMENTS.stream().noneMatch(lower::contains)) {
                    violations.add(new Violation(5, "{" + attribute + "} has no purchases, and a sentence naming "
                            + "it must say so, for example \"no previous purchases recorded\""));
                }
            }
        }
    }

    /** Rule 6: one or two sentences. */
    private static void checkLength(String text, List<Violation> violations) {
        int count = sentences(text).size();
        if (count < 1 || count > 2) {
            violations.add(new Violation(6, "the text has " + count + " sentences; it must have 1 or 2"));
        }
    }

    /**
     * Rule 8: a count shares its sentence with its own value, so a true
     * count cannot be written against another attribute. Sentence-level, not
     * grammatical: section 12.4 states what that leaves.
     */
    private static void checkBinding(String text, List<Violation> violations) {
        for (String sentence : sentences(text)) {
            Matcher placeholders = PLACEHOLDER.matcher(sentence);
            while (placeholders.find()) {
                String inside = placeholders.group(1);
                if (inside.endsWith(COUNT) && attributeOf(inside) != null) {
                    String attribute = attributeOf(inside);
                    if (!sentence.contains("{" + attribute + "}")) {
                        violations.add(new Violation(8, "{" + inside + "} must be in the same sentence as {"
                                + attribute + "}, so the count is stated against its own value"));
                    }
                }
            }
        }
    }

    /** The attribute a placeholder's contents name, or null if they are not one of the eight forms. */
    static String attributeOf(String inside) {
        String attribute = inside.endsWith(COUNT) ? inside.substring(0, inside.length() - COUNT.length()) : inside;
        return Evidence.ATTRIBUTES.contains(attribute) ? attribute : null;
    }

    static List<String> sentences(String text) {
        List<String> sentences = new ArrayList<>();
        for (String part : SENTENCE_END.split(text.strip())) {
            if (!part.isBlank()) {
                sentences.add(part);
            }
        }
        return sentences;
    }
}
