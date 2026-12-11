package com.example.softwareproject.explanation;

import com.example.softwareproject.catalog.ProductResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.example.softwareproject.explanation.Fixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Evidence construction (section 3, as amended in 11.4) and the template
 * fallback (section 5.1), which has to pass the validator by construction.
 */
class EvidenceAndTemplateTest {

    private final ExplanationValidator validator = new ExplanationValidator();

    // --------------------------------------------------------------- evidence

    @Test
    @DisplayName("Counts are per purchase, and a zero is present rather than absent")
    void countsArePerPurchaseWithZerosPresent() {
        ProductResponse recommended = product("R", "Vest top", "Garment Upper body", "Black", "Jersey Basic");
        ProductResponse blackTop = product("A", "Vest top", "Garment Upper body", "Black", "Ladies");
        ProductResponse blueTrousers = product("B", "Trousers", "Garment Lower body", "Blue", "Denim");

        Evidence evidence = EvidenceBuilder.build(List.of(recommended),
                List.of(blackTop, blackTop, blueTrousers)).getFirst();

        assertEquals("R", evidence.productId());
        assertEquals(Map.of("product_type", 2, "colour_group", 2, "product_group", 2, "department", 0),
                evidence.counts(), "bought twice counts twice; no Jersey Basic purchase is a zero");
        assertEquals("Black", evidence.attributes().get("colour_group"));
    }

    @Test
    @DisplayName("An attribute the product does not have is absent, not zero")
    void missingAttributeIsAbsent() {
        ProductResponse recommended = product("R", "Vest top", "Garment Upper body", null, "Jersey Basic");

        Evidence evidence = EvidenceBuilder.build(List.of(recommended), List.of()).getFirst();

        assertFalse(evidence.attributes().containsKey("colour_group"));
        assertFalse(evidence.counts().containsKey("colour_group"));
        assertEquals(0, evidence.counts().get("product_type"));
    }

    @Test
    @DisplayName("Evidence keeps the order of the recommendations")
    void orderIsKept() {
        List<Evidence> evidence = EvidenceBuilder.build(List.of(
                product("B", "T", "G", "C", "D"), product("A", "T", "G", "C", "D")), List.of());
        assertEquals(List.of("B", "A"), evidence.stream().map(Evidence::productId).toList());
    }

    // --------------------------------------------------------------- template

    @Test
    @DisplayName("The template passes the validator, then renders the evidence's numbers")
    void templateIsValid() {
        GeneratedExplanation template = ExplanationTemplate.from(top(), 1);

        assertEquals(List.of(), validator.validate(template, byId(top())), template.text());
        String rendered = ExplanationRenderer.render(template.text(), top());
        assertTrue(rendered.contains("53 in Black"), rendered);
        assertTrue(rendered.contains("12 in Garment Upper body"), rendered);
    }

    @Test
    @DisplayName("With every count zero the template acknowledges absence and still passes")
    void allZeroTemplate() {
        Evidence nothing = evidence(TOP, "Vest top", "Black", 0, "Garment Upper body", 0, "Jersey Basic", 0, 0);

        GeneratedExplanation template = ExplanationTemplate.from(nothing, 1);

        assertEquals(List.of(), validator.validate(template, byId(nothing)), template.text());
        String rendered = ExplanationRenderer.render(template.text(), nothing);
        assertTrue(rendered.toLowerCase().contains("no previous purchases"), rendered);
        assertFalse(rendered.matches(".*\\d.*"), "absence in words, not as a numeral: " + rendered);
    }

    @Test
    @DisplayName("A count of one reads correctly")
    void countOfOne() {
        Evidence once = evidence(TOP, "Vest top", "Black", 1, "Garment Upper body", 1, "Jersey Basic", 0, 1);

        String rendered = ExplanationRenderer.render(ExplanationTemplate.from(once, 1).text(), once);

        assertFalse(rendered.contains("1 items"), rendered);
    }

    @Test
    @DisplayName("A template over evidence with a missing colour still passes")
    void templateWithMissingColour() {
        Evidence partial = new Evidence(TOP,
                Map.of("product_type", "Vest top", "product_group", "Garment Upper body"),
                Map.of("product_type", 1, "product_group", 5));

        GeneratedExplanation template = ExplanationTemplate.from(partial, 1);

        assertEquals(List.of(), validator.validate(template, byId(partial)), template.text());
    }

    private static ProductResponse product(String id, String type, String group, String colour, String department) {
        return new ProductResponse(id, "Product " + id, type, group, colour, department, null, true, 0);
    }
}
