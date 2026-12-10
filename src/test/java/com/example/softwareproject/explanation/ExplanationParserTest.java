package com.example.softwareproject.explanation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.example.softwareproject.explanation.Fixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The structural half of section 9's malformed rows, under section 12's contract. */
class ExplanationParserTest {

    @Test
    @DisplayName("Well-formed output is read, placeholders untouched")
    void wellFormed() throws Exception {
        List<GeneratedExplanation> parsed = ExplanationParser.parse(response(List.of(honest(top(), 1))));

        assertEquals(1, parsed.size());
        assertEquals(TOP, parsed.getFirst().productId());
        assertEquals("The customer previously purchased items in {colour_group} {colour_group.count} times.",
                parsed.getFirst().text());
    }

    @Test
    @DisplayName("A claims field from the old contract is ignored, not trusted")
    void claimsAreIgnored() throws Exception {
        List<GeneratedExplanation> parsed = ExplanationParser.parse(
                "{\"explanations\":[{\"productId\":\"" + TOP + "\",\"rank\":1,\"text\":\"A top.\","
                        + "\"claims\":[{\"attribute\":\"colour_group\",\"value\":\"Black\",\"count\":99}]}]}");

        assertEquals("A top.", parsed.getFirst().text());
    }

    @Test
    @DisplayName("Prose instead of JSON is malformed")
    void prose() {
        assertThrows(MalformedOutputException.class,
                () -> ExplanationParser.parse("Here are your explanations: this top is lovely."));
    }

    @Test
    @DisplayName("An explanation without text is malformed")
    void missingText() {
        assertThrows(MalformedOutputException.class, () -> ExplanationParser.parse(
                "{\"explanations\":[{\"productId\":\"" + TOP + "\",\"rank\":1}]}"));
    }

    @Test
    @DisplayName("An empty explanations array is malformed")
    void emptyArray() {
        assertThrows(MalformedOutputException.class,
                () -> ExplanationParser.parse("{\"explanations\":[]}"));
    }
}
