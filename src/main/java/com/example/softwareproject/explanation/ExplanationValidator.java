package com.example.softwareproject.explanation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The seven rules of explanation-validator.md section 4, with rule 5 as
 * amended in section 11.2.
 *
 * Every rule compares strings and numbers. None interprets what a sentence
 * means, which is what makes the result reproducible: section 2's central
 * claim. Where a rule cannot be decided mechanically it errs towards
 * rejection, because a spurious template costs little and a fabricated count
 * shown to a customer is the failure this exists to prevent (section 10).
 *
 * Plain Java, no Spring: the deciding class must be testable without a
 * context (CLAUDE.md section 2).
 */
public final class ExplanationValidator {

    /** Rule 4. Matched as word prefixes, so "preferences" is caught by "preference". */
    static final List<String> FORBIDDEN = List.of(
            "preference", "preferred", "prefers", "favourite", "favorite", "loves", "likes", "enjoys");

    /** Rule 5: the phrases that acknowledge a zero, matched case-insensitively. */
    static final List<String> ACKNOWLEDGEMENTS = List.of(
            "no previous purchase", "no prior purchase", "no purchases", "no recorded purchase",
            "not previously purchased", "not purchased", "never purchased",
            "has not bought", "hasn't bought", "not bought");

    private static final Pattern INTEGER = Pattern.compile("\\d+");
    private static final Pattern ZERO = Pattern.compile("(?<!\\d)0(?!\\d)");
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

        // Rule 1. Without the product's evidence, rules 2, 5 and 7 have
        // nothing to compare against, so they are not run.
        Evidence facts = evidence.get(explanation.productId());
        if (facts == null) {
            violations.add(new Violation(1,
                    "product " + explanation.productId() + " was not among the recommended products"));
        } else {
            for (Claim claim : explanation.claims()) {
                checkClaim(claim, facts, violations);
            }
            checkZeros(explanation.claims(), facts, text, violations);
        }

        checkNumbers(explanation.claims(), text, violations);
        checkVocabulary(text, violations);
        checkLength(text, violations);
        return violations;
    }

    /** Rules 7 then 2: the attribute must exist, then value and count must match exactly. */
    private static void checkClaim(Claim claim, Evidence facts, List<Violation> violations) {
        String evidenced = facts.attributes().get(claim.attribute());
        if (evidenced == null) {
            violations.add(new Violation(7,
                    "attribute " + claim.attribute() + " is not in the evidence for this product"));
            return;
        }
        if (!evidenced.equals(claim.value())) {
            violations.add(new Violation(2, "you claimed " + claim.attribute() + " " + claim.value()
                    + "; the evidence says " + evidenced));
            return;
        }
        int count = facts.counts().get(claim.attribute());
        if (count != claim.count()) {
            violations.add(new Violation(2, "you claimed " + claim.attribute() + " " + claim.value()
                    + " count " + claim.count() + "; the evidence says " + count));
        }
    }

    /** Rule 3: every integer in the text is a claimed count. */
    private static void checkNumbers(List<Claim> claims, String text, List<Violation> violations) {
        Set<String> claimed = new HashSet<>();
        claims.forEach(claim -> claimed.add(Integer.toString(claim.count())));
        Matcher numbers = INTEGER.matcher(text);
        while (numbers.find()) {
            String number = numbers.group();
            String normalised = number.replaceFirst("^0+(?=\\d)", "");
            if (!claimed.contains(normalised)) {
                violations.add(new Violation(3,
                        "the text contains " + number + ", which is not a count in your claims"));
            }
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
     * Rule 5, section 11.2: a zero is acknowledged in words in every sentence
     * that names its value, and never written as a numeral.
     */
    private static void checkZeros(List<Claim> claims, Evidence facts, String text,
                                   List<Violation> violations) {
        List<Claim> zeros = claims.stream()
                .filter(claim -> claim.count() == 0 && facts.attributes().containsKey(claim.attribute()))
                .toList();
        if (zeros.isEmpty()) {
            return;
        }
        if (ZERO.matcher(text).find()) {
            violations.add(new Violation(5,
                    "a zero count must be stated as an absence in words, not as the numeral 0"));
        }
        for (String sentence : sentences(text)) {
            String lower = sentence.toLowerCase(Locale.ROOT);
            for (Claim zero : zeros) {
                if (zero.value() != null && lower.contains(zero.value().toLowerCase(Locale.ROOT))
                        && ACKNOWLEDGEMENTS.stream().noneMatch(lower::contains)) {
                    violations.add(new Violation(5, zero.attribute() + " " + zero.value()
                            + " has no purchases and must be stated as an absence"));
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
