package com.example.softwareproject.explanation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.example.softwareproject.explanation.Fixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rules of docs/design/explanation-validator.md section 12.2, which
 * replaced section 4's after defect 21.
 *
 * The model writes placeholders and the server writes every number and every
 * evidence value, so these cases are written in placeholder form. Each
 * invalid case asserts the rule that caught it, not only that something did:
 * a case that fails for the wrong reason would pass a weaker validator.
 */
class ExplanationValidatorTest {

    private final ExplanationValidator validator = new ExplanationValidator();

    /** TOP: Black 53, Garment Upper body 12, Vest top 3, Jersey Basic 0. */
    private final Map<String, Evidence> evidence = byId(top(), other(), noColour());

    private static final String NO_COLOUR = "0000000003";

    @Test
    @DisplayName("Placeholders for values and counts that the evidence holds are valid")
    void placeholdersAreValid() {
        assertEquals(List.of(), validate(TOP,
                "A vest top in {colour_group}. The customer previously purchased items in {colour_group} "
                        + "{colour_group.count} times and items in {product_group} {product_group.count} times."));
    }

    @Test
    @DisplayName("Text with no placeholders and no numbers is valid")
    void plainDescriptionIsValid() {
        assertEquals(List.of(), validate(TOP, "A black vest top for everyday wear."));
    }

    // ---------------------------------------------------------------- rule 1

    @Test
    @DisplayName("Rule 1: an explanation of a product that was not recommended")
    void productNotInSet() {
        assertRules(List.of(1), validate("9999999999",
                "The customer previously purchased items in {colour_group} {colour_group.count} times."));
    }

    // ---------------------------------------------------------------- rule 2

    @Test
    @DisplayName("Rule 2: a placeholder that is not one of the eight forms")
    void malformedPlaceholder() {
        assertRules(List.of(2), validate(TOP, "Bought in {colour} before."));
    }

    @Test
    @DisplayName("Rule 2: a placeholder with an unknown suffix")
    void unknownSuffix() {
        assertRules(List.of(2), validate(TOP, "Items in {colour_group} {colour_group.total} times."));
    }

    @Test
    @DisplayName("Rule 2: an attribute outside the four evidence attributes")
    void inventedAttribute() {
        assertRules(List.of(2), validate(TOP, "Made of {fabric}, like {fabric.count} earlier purchases."));
    }

    // ---------------------------------------------------------------- rule 3

    @Test
    @DisplayName("Rule 3: the model writes a digit itself")
    void digit() {
        List<Violation> violations = validate(TOP, "The customer previously purchased items in {colour_group} 73 times.");

        assertRules(List.of(3), violations);
        assertTrue(violations.getFirst().detail().contains("73"),
                "the detail names the number, for the retry prompt: " + violations);
    }

    @Test
    @DisplayName("Rule 3: defect 21 -- a count in words with nothing declared")
    void countInWords() {
        assertRules(List.of(3), validate(TOP, "You have bought three pairs of trousers before."));
    }

    @Test
    @DisplayName("Rule 3: number words are matched case-insensitively")
    void capitalisedNumberWord() {
        assertRules(List.of(3), validate(TOP, "Twelve earlier purchases were in {colour_group}."));
    }

    @Test
    @DisplayName("Rule 3: once, twice and dozen are counts")
    void frequencyWords() {
        assertRules(List.of(3), validate(TOP, "Bought twice in {colour_group}."));
        assertRules(List.of(3), validate(TOP, "A dozen purchases in {colour_group}."));
    }

    @Test
    @DisplayName("Rule 3: a vague amount is a quantity the database did not state")
    void vagueAmount() {
        assertRules(List.of(3), validate(TOP, "The customer has bought many items in {colour_group}."));
        assertRules(List.of(3), validate(TOP, "Several earlier purchases were in {colour_group}."));
        assertRules(List.of(3), validate(TOP, "A few earlier purchases were in {colour_group}."));
    }

    @Test
    @DisplayName("Rule 3: a number word inside another word is not a number")
    void wordBoundaries() {
        assertEquals(List.of(), validate(TOP,
                "For someone who bought items in {colour_group} {colour_group.count} times."));
        assertEquals(List.of(), validate(TOP, "Often worn in Germany, items in {colour_group} {colour_group.count} times."));
    }

    @Test
    @DisplayName("Rule 3: a size in the text is flagged too -- the documented limitation")
    void sizeIsFlagged() {
        assertRules(List.of(3), validate(TOP,
                "A vest top in size 38. Items in {colour_group} {colour_group.count} times."));
    }

    // ---------------------------------------------------------------- rule 4

    @Test
    @DisplayName("Rule 4: the text says preference")
    void preference() {
        assertRules(List.of(4), validate(TOP,
                "Matches a preference for {colour_group}, bought {colour_group.count} times in {colour_group}."));
    }

    @Test
    @DisplayName("Rule 4: matching is case-insensitive, and inflected forms are caught")
    void preferredCapitalised() {
        assertRules(List.of(4), validate(TOP, "Preferred colour {colour_group}."));
        assertRules(List.of(4), validate(TOP, "Fits the customer's preferences for {colour_group}."));
    }

    // ---------------------------------------------------------------- rule 5

    @Test
    @DisplayName("Rule 5: a count placeholder for a zero count")
    void zeroCountPlaceholder() {
        assertRules(List.of(5), validate(TOP,
                "The customer purchased items from {department} {department.count} times."));
    }

    @Test
    @DisplayName("Rule 5: a zero-count value asserted as evidence")
    void zeroAssertedAsEvidence() {
        assertRules(List.of(5), validate(TOP,
                "A vest top from {department}, a department this customer buys from."));
    }

    @Test
    @DisplayName("Rule 5: a zero-count value acknowledged as absent is valid")
    void zeroAcknowledged() {
        assertEquals(List.of(), validate(TOP,
                "A vest top from {department}, with no previous purchases recorded in that department."));
    }

    // ---------------------------------------------------------------- rule 6

    @Test
    @DisplayName("Rule 6: three sentences")
    void threeSentences() {
        assertRules(List.of(6), validate(TOP,
                "A vest top. It is in {colour_group}. Items in {colour_group} {colour_group.count} times."));
    }

    @Test
    @DisplayName("Rule 6: empty text")
    void emptyText() {
        assertRules(List.of(6), validate(TOP, "  "));
    }

    // ---------------------------------------------------------------- rule 7

    @Test
    @DisplayName("Rule 7: an evidence attribute this product does not have")
    void attributeAbsentFromThisProduct() {
        assertRules(List.of(7), validate(NO_COLOUR,
                "Items in {colour_group} {colour_group.count} times."));
    }

    // ---------------------------------------------------------------- rule 8

    @Test
    @DisplayName("Rule 8: defect 21 -- a true count stated against another attribute")
    void countWithoutItsValue() {
        // The colour count, written beside a product type: "You bought 53
        // Vest tops". Every number is the server's, and still it is a lie
        // unless the count shares its sentence with its own value.
        assertRules(List.of(8), validate(TOP, "You bought {colour_group.count} {product_type} items."));
    }

    @Test
    @DisplayName("Rule 8: the value in another sentence does not bind the count")
    void valueInAnotherSentence() {
        assertRules(List.of(8), validate(TOP,
                "A vest top in {colour_group}. The customer bought {colour_group.count} items before."));
    }

    @Test
    @DisplayName("Several rules broken at once are all reported")
    void severalRules() {
        assertRules(List.of(3, 4), validate(TOP, "Loves {colour_group}, bought many times."));
    }

    // ---------------------------------------------------------------- helpers

    private static Evidence noColour() {
        return new Evidence(NO_COLOUR,
                Map.of("product_type", "Vest top", "product_group", "Garment Upper body"),
                Map.of("product_type", 1, "product_group", 5));
    }

    private List<Violation> validate(String productId, String text) {
        return validator.validate(new GeneratedExplanation(productId, 1, text), evidence);
    }

    private static void assertRules(List<Integer> expected, List<Violation> violations) {
        assertEquals(expected, violations.stream().map(Violation::rule).distinct().sorted().toList(),
                violations.toString());
    }
}
