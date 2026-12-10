package com.example.softwareproject.explanation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Generate, validate, retry, fall back: section 5.
 *
 * Validation and retry are per explanation. Attempt 1 asks for everything;
 * attempt 2 asks again for the failures only, with what was wrong named;
 * attempt 3 asks one product per request; anything still failing gets the
 * template. A model that cannot be reached ends the loop at once: retrying an
 * unreachable server three times only multiplies the wait (section 8).
 *
 * There is no path by which unvalidated text reaches the result: an
 * explanation is either GENERATED, having passed the validator, or TEMPLATE.
 */
public final class ExplanationWorkflow {

    public static final int MAX_ATTEMPTS = 3;

    private final ExplanationModel model;
    private final AttemptRecorder recorder;
    private final ExplanationValidator validator = new ExplanationValidator();

    public ExplanationWorkflow(ExplanationModel model, AttemptRecorder recorder) {
        this.model = model;
        this.recorder = recorder;
    }

    /** @param evidence one entry per product, in rank order */
    public ExplanationResult explain(UUID customerId, List<Evidence> evidence) {
        Map<String, Evidence> byId = new LinkedHashMap<>();
        evidence.forEach(item -> byId.put(item.productId(), item));

        Map<String, Explanation> done = new HashMap<>();
        Map<String, Integer> attemptsMade = new HashMap<>();
        Map<String, List<Violation>> lastViolations = new HashMap<>();
        boolean unavailable = false;

        attempts:
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            List<String> pending = byId.keySet().stream().filter(id -> !done.containsKey(id)).toList();
            if (pending.isEmpty()) {
                break;
            }
            List<List<String>> batches = attempt < MAX_ATTEMPTS
                    ? List.of(pending)
                    : pending.stream().map(List::of).toList();

            for (List<String> batch : batches) {
                List<Evidence> asked = batch.stream().map(byId::get).toList();
                String prompt = attempt == 1 ? PromptBuilder.initial(asked)
                        : PromptBuilder.retry(asked, lastViolations);
                batch.forEach(id -> attemptsMade.put(id, attemptsMade.getOrDefault(id, 0) + 1));

                long started = System.nanoTime();
                String raw;
                try {
                    raw = model.generate(prompt);
                } catch (ModelUnavailableException e) {
                    long latency = elapsedMs(started);
                    for (String id : byId.keySet()) {
                        if (!done.containsKey(id) && attemptsMade.containsKey(id)) {
                            record(customerId, id, attemptsMade.get(id), AttemptRecord.Outcome.TIMEOUT,
                                    List.of(), latency);
                        }
                    }
                    unavailable = true;
                    break attempts;
                }
                long latency = elapsedMs(started);

                List<GeneratedExplanation> parsed;
                try {
                    parsed = ExplanationParser.parse(raw);
                } catch (MalformedOutputException e) {
                    for (String id : batch) {
                        record(customerId, id, attempt, AttemptRecord.Outcome.MALFORMED, List.of(), latency);
                        lastViolations.put(id, List.of(new Violation(0,
                                "the answer was not the required JSON (" + e.getMessage() + ")")));
                    }
                    continue;
                }

                Map<String, GeneratedExplanation> returned = new HashMap<>();
                for (GeneratedExplanation explanation : parsed) {
                    if (!byId.containsKey(explanation.productId())) {
                        // Rule 1: an explanation of a product nobody asked
                        // about. Recorded, because it is a measured failure of
                        // the model, and otherwise discarded.
                        record(customerId, explanation.productId(), attempt,
                                AttemptRecord.Outcome.INVALID, List.of(1), latency);
                        continue;
                    }
                    returned.putIfAbsent(explanation.productId(), explanation);
                }

                for (String id : batch) {
                    GeneratedExplanation explanation = returned.get(id);
                    if (explanation == null) {
                        record(customerId, id, attempt, AttemptRecord.Outcome.MALFORMED, List.of(), latency);
                        lastViolations.put(id, List.of(new Violation(0, "the answer did not include this product")));
                        continue;
                    }
                    List<Violation> violations = validator.validate(explanation, byId);
                    if (violations.isEmpty()) {
                        record(customerId, id, attempt, AttemptRecord.Outcome.VALID, List.of(), latency);
                        // Section 12.1: only now, validated, are the
                        // evidence's values and counts written in.
                        done.put(id, new Explanation(id, ExplanationRenderer.render(explanation.text(), byId.get(id)),
                                Explanation.Source.GENERATED, attempt));
                    } else {
                        record(customerId, id, attempt, AttemptRecord.Outcome.INVALID,
                                violations.stream().map(Violation::rule).distinct().sorted().toList(), latency);
                        lastViolations.put(id, violations);
                    }
                }
            }
        }

        List<Explanation> explanations = new ArrayList<>(byId.size());
        int rank = 1;
        for (Evidence item : evidence) {
            Explanation generated = done.get(item.productId());
            explanations.add(generated != null ? generated
                    : template(item, rank, Math.max(1, attemptsMade.getOrDefault(item.productId(), 0))));
            rank++;
        }
        return new ExplanationResult(List.copyOf(explanations),
                unavailable ? ExplanationResult.Fallback.MODEL_UNAVAILABLE : null);
    }

    /**
     * Templates for every product, without asking the model: for when
     * generation could not be queued or failed with an error of the
     * application's own (defects 28 and 30). Attempts are 0, because the model
     * was not asked about any of them.
     */
    public static ExplanationResult templates(List<Evidence> evidence, ExplanationResult.Fallback why) {
        List<Explanation> explanations = new ArrayList<>(evidence.size());
        int rank = 1;
        for (Evidence item : evidence) {
            explanations.add(template(item, rank++, 0));
        }
        return new ExplanationResult(List.copyOf(explanations), why);
    }

    private static Explanation template(Evidence item, int rank, int attempts) {
        return new Explanation(item.productId(),
                ExplanationRenderer.render(ExplanationTemplate.from(item, rank).text(), item),
                Explanation.Source.TEMPLATE, attempts);
    }

    private void record(UUID customerId, String productId, int attempt, AttemptRecord.Outcome outcome,
                        List<Integer> violations, long latencyMs) {
        recorder.record(new AttemptRecord(customerId, productId, attempt, outcome, violations, latencyMs,
                model.name(), PromptBuilder.PROMPT_VERSION));
    }

    private static long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
