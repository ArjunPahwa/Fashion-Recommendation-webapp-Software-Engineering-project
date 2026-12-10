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
        throw new UnsupportedOperationException("defect 21: rules of section 12.2 not yet implemented");
    }
}
