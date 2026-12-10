package com.example.softwareproject.explanation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.example.softwareproject.explanation.Fixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Section 12. The prompt asks and the validator decides, so these check only
 * that the prompt asks for the contract the validator enforces.
 */
class PromptBuilderTest {

    @Test
    @DisplayName("The contract change is a new prompt version, so no old output is served from cache")
    void versionChanged() {
        assertEquals("v2", PromptBuilder.PROMPT_VERSION);
    }

    @Test
    @DisplayName("The prompt asks for placeholders and no longer for claims")
    void asksForPlaceholders() {
        String prompt = PromptBuilder.initial(List.of(top()));

        assertTrue(prompt.contains("{colour_group.count}"), prompt);
        assertFalse(prompt.contains("\"claims\""), prompt);
    }
}
