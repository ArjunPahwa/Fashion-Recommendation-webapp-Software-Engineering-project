package com.example.softwareproject.explanation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import static com.example.softwareproject.explanation.AttemptRecord.Outcome.*;
import static com.example.softwareproject.explanation.Fixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The retry, malformed and timeout rows of section 9: generate, validate per
 * explanation, retry only the failures, fall back to the template.
 *
 * The model is scripted: each call takes the next response, and every prompt
 * is kept so a test can say what was asked for on each attempt.
 */
class ExplanationWorkflowTest {

    private static final UUID CUSTOMER = UUID.fromString("00000000-0000-0000-0000-00000000000c");

    private final List<AttemptRecord> attempts = new ArrayList<>();

    // ------------------------------------------------------------------ retry

    @Test
    @DisplayName("Nine of ten valid: only the one failure is regenerated")
    void onlyTheFailureIsRegenerated() {
        List<Evidence> ten = many(10);
        Evidence failing = ten.get(9);
        List<String> first = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            first.add(honest(ten.get(i), i + 1));
        }
        first.add(inflated(failing, 10, 99));
        ScriptedModel model = new ScriptedModel(response(first), response(List.of(honest(failing, 10))));

        ExplanationResult result = workflow(model).explain(CUSTOMER, ten);

        assertEquals(2, model.prompts.size());
        String retry = model.prompts.get(1);
        assertTrue(retry.contains(failing.productId()), retry);
        for (int i = 0; i < 9; i++) {
            assertFalse(retry.contains(ten.get(i).productId()),
                    "a valid explanation must not be regenerated: " + ten.get(i).productId());
        }
        assertTrue(result.explanations().stream()
                .allMatch(explanation -> explanation.source() == Explanation.Source.GENERATED));
        assertEquals(2, result.explanations().get(9).attempts());
        assertEquals(1, result.explanations().get(0).attempts());
        assertEquals(10, result.explanations().size());
    }

    @Test
    @DisplayName("Failure on attempt 1, pass on attempt 2: valid, attempt recorded as 2")
    void passOnSecondAttempt() {
        ScriptedModel model = new ScriptedModel(
                response(List.of(inflated(top(), 1, 73))), response(List.of(honest(top(), 1))));

        Explanation explanation = workflow(model).explain(CUSTOMER, List.of(top())).explanations().getFirst();

        assertEquals(Explanation.Source.GENERATED, explanation.source());
        assertEquals(2, explanation.attempts());
        assertEquals(List.of(INVALID, VALID), outcomes(TOP));
        assertEquals(List.of(3), attempts.getFirst().violations());
        assertEquals("test-model", attempts.getFirst().modelName());
        assertEquals(PromptBuilder.PROMPT_VERSION, attempts.getFirst().promptVersion());
    }

    @Test
    @DisplayName("Failure on all three attempts: the template, marked as such")
    void allAttemptsFail() {
        ScriptedModel model = new ScriptedModel(
                response(List.of(inflated(top(), 1, 73))),
                response(List.of(inflated(top(), 1, 73))),
                response(List.of(inflated(top(), 1, 73))));

        ExplanationResult result = workflow(model).explain(CUSTOMER, List.of(top()));

        Explanation explanation = result.explanations().getFirst();
        assertEquals(Explanation.Source.TEMPLATE, explanation.source());
        assertEquals(3, explanation.attempts());
        assertEquals(ExplanationRenderer.render(ExplanationTemplate.from(top(), 1).text(), top()),
                explanation.text());
        assertEquals(List.of(INVALID, INVALID, INVALID), outcomes(TOP));
        assertFalse(result.modelUnavailable(), "the model answered; it was the answers that failed");
    }

    @Test
    @DisplayName("Attempt 3 asks for one product per request")
    void thirdAttemptIsOnePerRequest() {
        ScriptedModel model = new ScriptedModel(
                response(List.of(inflated(top(), 1, 73), inflated(other(), 2, 40))),
                response(List.of(inflated(top(), 1, 73), inflated(other(), 2, 40))),
                response(List.of(inflated(top(), 1, 73))),
                response(List.of(inflated(other(), 2, 40))));

        workflow(model).explain(CUSTOMER, List.of(top(), other()));

        assertEquals(4, model.prompts.size(), "one call, one call, then one per product");
        assertTrue(model.prompts.get(2).contains(TOP) && !model.prompts.get(2).contains(OTHER));
        assertTrue(model.prompts.get(3).contains(OTHER) && !model.prompts.get(3).contains(TOP));
    }

    @Test
    @DisplayName("The attempt-2 prompt names the violation with the expected and actual values")
    void violationsAreNamed() {
        ScriptedModel model = new ScriptedModel(
                response(List.of(inflated(top(), 1, 73))), response(List.of(honest(top(), 1))));

        workflow(model).explain(CUSTOMER, List.of(top()));

        String retry = model.prompts.get(1);
        assertTrue(retry.contains("73"), retry);
    }

    @Test
    @DisplayName("A valid explanation is shown with the evidence's numbers, not placeholders")
    void validExplanationIsRendered() {
        ScriptedModel model = new ScriptedModel(response(List.of(honest(top(), 1))));

        Explanation explanation = workflow(model).explain(CUSTOMER, List.of(top())).explanations().getFirst();

        assertEquals(Explanation.Source.GENERATED, explanation.source());
        assertEquals("The customer previously purchased items in Black 53 times.", explanation.text());
    }

    // -------------------------------------------------------------- malformed

    @Test
    @DisplayName("Prose instead of JSON is MALFORMED and retried")
    void proseIsRetried() {
        assertMalformedThenValid("I think this customer would like this top.");
    }

    @Test
    @DisplayName("JSON missing text is MALFORMED and retried")
    void missingTextIsRetried() {
        assertMalformedThenValid(
                "{\"explanations\":[{\"productId\":\"" + TOP + "\",\"rank\":1}]}");
    }

    @Test
    @DisplayName("An empty explanations array is MALFORMED and retried")
    void emptyArrayIsRetried() {
        assertMalformedThenValid("{\"explanations\":[]}");
    }

    @Test
    @DisplayName("A product the model left out is retried rather than lost")
    void omittedProductIsRetried() {
        ScriptedModel model = new ScriptedModel(
                response(List.of(honest(top(), 1))), response(List.of(honest(other(), 2))));

        ExplanationResult result = workflow(model).explain(CUSTOMER, List.of(top(), other()));

        assertEquals(2, model.prompts.size());
        assertEquals(Explanation.Source.GENERATED, result.explanations().get(1).source());
        assertEquals(List.of(MALFORMED, VALID), outcomes(OTHER));
    }

    // ---------------------------------------------------------------- timeout

    @Test
    @DisplayName("The model unreachable: templates at once, no retry loop")
    void unreachableModel() {
        ScriptedModel model = new ScriptedModel();
        model.unavailable = true;

        ExplanationResult result = workflow(model).explain(CUSTOMER, List.of(top(), other()));

        assertEquals(1, model.prompts.size(), "one attempt, not three");
        assertTrue(result.modelUnavailable());
        assertTrue(result.explanations().stream()
                .allMatch(explanation -> explanation.source() == Explanation.Source.TEMPLATE));
        assertEquals(List.of(TIMEOUT), outcomes(TOP));
        assertEquals(List.of(TIMEOUT), outcomes(OTHER));
    }

    @Test
    @DisplayName("The model lost mid-retry: what is still failing gets the template, nothing else is retried")
    void unreachableOnRetry() {
        ScriptedModel model = new ScriptedModel(response(List.of(honest(top(), 1), inflated(other(), 2, 40))));
        model.unavailableAfter = 1;

        ExplanationResult result = workflow(model).explain(CUSTOMER, List.of(top(), other()));

        assertEquals(Explanation.Source.GENERATED, result.explanations().get(0).source());
        assertEquals(Explanation.Source.TEMPLATE, result.explanations().get(1).source());
        assertTrue(result.modelUnavailable());
        assertEquals(2, model.prompts.size());
    }

    // ---------------------------------------------------------------- helpers

    private void assertMalformedThenValid(String firstResponse) {
        ScriptedModel model = new ScriptedModel(firstResponse, response(List.of(honest(top(), 1))));

        Explanation explanation = workflow(model).explain(CUSTOMER, List.of(top())).explanations().getFirst();

        assertEquals(Explanation.Source.GENERATED, explanation.source());
        assertEquals(2, explanation.attempts());
        assertEquals(List.of(MALFORMED, VALID), outcomes(TOP));
    }

    private ExplanationWorkflow workflow(ExplanationModel model) {
        return new ExplanationWorkflow(model, attempts::add);
    }

    private List<AttemptRecord.Outcome> outcomes(String productId) {
        return attempts.stream()
                .filter(attempt -> attempt.productId().equals(productId))
                .map(AttemptRecord::outcome)
                .toList();
    }

    static final class ScriptedModel implements ExplanationModel {

        final List<String> prompts = new ArrayList<>();
        private final Deque<String> responses;
        boolean unavailable;
        int unavailableAfter = Integer.MAX_VALUE;

        ScriptedModel(String... responses) {
            this.responses = new ArrayDeque<>(List.of(responses));
        }

        @Override
        public String name() {
            return "test-model";
        }

        @Override
        public String generate(String prompt) throws ModelUnavailableException {
            prompts.add(prompt);
            if (unavailable || prompts.size() > unavailableAfter) {
                throw new ModelUnavailableException("connection refused", null);
            }
            if (responses.isEmpty()) {
                throw new AssertionError("the model was called more times than the test scripted");
            }
            return responses.removeFirst();
        }
    }
}
