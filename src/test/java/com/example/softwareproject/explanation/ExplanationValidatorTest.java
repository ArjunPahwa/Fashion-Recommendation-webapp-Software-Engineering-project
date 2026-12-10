package com.example.softwareproject.explanation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.example.softwareproject.explanation.Fixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rule rows of section 9 of docs/design/explanation-validator.md.
 *
 * Each invalid case asserts the rule that caught it, not only that something
 * did: a case that fails for the wrong reason would pass a weaker validator.
 */
class ExplanationValidatorTest {

    private final ExplanationValidator validator = new ExplanationValidator();
    private final Map<String, Evidence> evidence = byId(top(), other());

    private static final Claim BLACK = new Claim("colour_group", "Black", 53);
    private static final Claim UPPER = new Claim("product_group", "Garment Upper body", 12);

    @Test
    @DisplayName("A claim exactly matching the evidence is valid")
    void exactClaimIsValid() {
        assertEquals(List.of(), validate(TOP,
                "A black vest top. The customer previously purchased items in Black 53 times "
                        + "and items in Garment Upper body 12 times.",
                BLACK, UPPER));
    }

    // ---------------------------------------------------------------- rule 1

    @Test
    @DisplayName("Rule 1: an explanation of a product that was not recommended")
    void productNotInSet() {
        assertRules(List.of(1), validate("9999999999",
                "The customer previously purchased items in Black 53 times.", BLACK));
    }

    // ---------------------------------------------------------------- rule 2

    @Test
    @DisplayName("Rule 2: claim count 73 where the evidence says 53")
    void wrongCount() {
        List<Violation> violations = validate(TOP,
                "The customer previously purchased items in Black 73 times.",
                new Claim("colour_group", "Black", 73));

        assertRules(List.of(2), violations);
        assertTrue(violations.getFirst().detail().contains("73")
                        && violations.getFirst().detail().contains("53"),
                "the detail names both numbers, for the retry prompt: " + violations);
    }

    @Test
    @DisplayName("Rule 2: claim value Dark Blue where the evidence says Blue")
    void wrongValue() {
        assertRules(List.of(2), validate(OTHER,
                "The customer previously purchased items in Dark Blue 4 times.",
                new Claim("colour_group", "Dark Blue", 4)));
    }

    // ---------------------------------------------------------------- rule 3

    @Test
    @DisplayName("Rule 3: honest claims, a fabricated number in the text")
    void fabricatedNumberInText() {
        assertRules(List.of(3), validate(TOP,
                "The customer previously purchased items in Black 73 times.", BLACK));
    }

    @Test
    @DisplayName("Rule 3: a size in the text is flagged too -- the documented limitation")
    void sizeIsFlagged() {
        // Section 10: the validator prefers a false positive to a false
        // negative. A size is indistinguishable from a count to a scan for
        // integers, and the prompt forbids numerals other than counts.
        assertRules(List.of(3), validate(TOP,
                "A vest top in size 38. The customer previously purchased items in Black 53 times.",
                BLACK));
    }

    // ---------------------------------------------------------------- rule 4

    @Test
    @DisplayName("Rule 4: the text says preference")
    void preference() {
        assertRules(List.of(4), validate(TOP,
                "Matches a preference for Black, bought 53 times.", BLACK));
    }

    @Test
    @DisplayName("Rule 4: matching is case-insensitive")
    void preferredCapitalised() {
        assertRules(List.of(4), validate(TOP,
                "Preferred colour Black, bought 53 times.", BLACK));
    }

    @Test
    @DisplayName("Rule 4: an inflected form of a forbidden word is caught")
    void inflectedForm() {
        assertRules(List.of(4), validate(TOP,
                "Fits the customer's preferences: Black, bought 53 times.", BLACK));
    }

    // ---------------------------------------------------------------- rule 5

    @Test
    @DisplayName("Rule 5: a zero count asserted as evidence")
    void zeroAssertedAsEvidence() {
        assertRules(List.of(5), validate(TOP,
                "A vest top from Jersey Basic, a department this customer buys from.",
                new Claim("department", "Jersey Basic", 0)));
    }

    @Test
    @DisplayName("Rule 5: the numeral 0 is not an acknowledgement")
    void zeroAsANumeral() {
        assertRules(List.of(5), validate(TOP,
                "The customer purchased items from Jersey Basic 0 times.",
                new Claim("department", "Jersey Basic", 0)));
    }

    @Test
    @DisplayName("Rule 5: a zero count acknowledged as absent is valid")
    void zeroAcknowledged() {
        assertEquals(List.of(), validate(TOP,
                "A vest top from Jersey Basic, with no previous purchases recorded in that department.",
                new Claim("department", "Jersey Basic", 0)));
    }

    // ---------------------------------------------------------------- rule 6

    @Test
    @DisplayName("Rule 6: three sentences")
    void threeSentences() {
        assertRules(List.of(6), validate(TOP,
                "A vest top. It is black. The customer previously purchased items in Black 53 times.",
                BLACK));
    }

    @Test
    @DisplayName("Rule 6: empty text")
    void emptyText() {
        assertRules(List.of(6), validate(TOP, "  ", BLACK));
    }

    // ---------------------------------------------------------------- rule 7

    @Test
    @DisplayName("Rule 7: a claim on an attribute outside the evidence set")
    void inventedAttribute() {
        assertRules(List.of(7), validate(TOP,
                "Made of cotton, bought 53 times.", new Claim("fabric", "Cotton", 53)));
    }

    @Test
    @DisplayName("Several rules broken at once are all reported")
    void severalRules() {
        assertRules(List.of(2, 4), validate(TOP,
                "Loves Black, bought 73 times.", new Claim("colour_group", "Black", 73)));
    }

    // ---------------------------------------------------------------- helpers

    private List<Violation> validate(String productId, String text, Claim... claims) {
        return validator.validate(new GeneratedExplanation(productId, 1, text, List.of(claims)), evidence);
    }

    private static void assertRules(List<Integer> expected, List<Violation> violations) {
        assertEquals(expected, violations.stream().map(Violation::rule).distinct().sorted().toList(),
                violations.toString());
    }
}
