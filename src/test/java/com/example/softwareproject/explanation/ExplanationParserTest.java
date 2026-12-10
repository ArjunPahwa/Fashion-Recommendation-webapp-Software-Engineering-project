package com.example.softwareproject.explanation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.example.softwareproject.explanation.Fixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The structural half of section 9's malformed rows. */
class ExplanationParserTest {

    @Test
    @DisplayName("Well-formed output is read into explanations")
    void wellFormed() throws Exception {
        List<GeneratedExplanation> parsed = ExplanationParser.parse(response(List.of(honest(top(), 1))));

        assertEquals(1, parsed.size());
        assertEquals(TOP, parsed.getFirst().productId());
        assertEquals(List.of(new Claim("colour_group", "Black", 53)), parsed.getFirst().claims());
    }

    @Test
    @DisplayName("Prose instead of JSON is malformed")
    void prose() {
        assertThrows(MalformedOutputException.class,
                () -> ExplanationParser.parse("Here are your explanations: this top is lovely."));
    }

    @Test
    @DisplayName("JSON missing claims is malformed")
    void missingClaims() {
        assertThrows(MalformedOutputException.class, () -> ExplanationParser.parse(
                "{\"explanations\":[{\"productId\":\"" + TOP + "\",\"rank\":1,\"text\":\"A top.\"}]}"));
    }

    @Test
    @DisplayName("An empty explanations array is malformed")
    void emptyArray() {
        assertThrows(MalformedOutputException.class,
                () -> ExplanationParser.parse("{\"explanations\":[]}"));
    }

    @Test
    @DisplayName("A claim without a count is malformed, not a claim of zero")
    void claimWithoutCount() {
        assertThrows(MalformedOutputException.class, () -> ExplanationParser.parse(response(List.of(
                "{\"productId\":\"" + TOP + "\",\"rank\":1,\"text\":\"A top.\","
                        + "\"claims\":[{\"attribute\":\"colour_group\",\"value\":\"Black\"}]}"))));
    }
}
