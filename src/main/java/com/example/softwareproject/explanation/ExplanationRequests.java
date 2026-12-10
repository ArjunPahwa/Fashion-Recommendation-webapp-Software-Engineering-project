package com.example.softwareproject.explanation;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.github.benmanes.caffeine.cache.Ticker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Asynchronous generation behind the section 6.1 cache key, with section
 * 11.1's evidence hash standing in for evidenceVersion.
 *
 * A request never waits for the model. It reports READY if the result is
 * cached, and otherwise starts generation once -- a second request for the
 * same key while the first is in flight does not start another -- and reports
 * PENDING.
 */
public final class ExplanationRequests {

    private static final Logger log = LoggerFactory.getLogger(ExplanationRequests.class);

    public enum Status {
        READY, PENDING
    }

    private final ExplanationWorkflow workflow;
    private final String modelName;
    private final Executor executor;
    /** How long explanations the model produced, or failed to, are kept. */
    static final Duration LIFETIME = Duration.ofHours(24);

    /**
     * How long templates made because the model was unreachable are kept
     * (explanation-validator.md section 11.5). Short, so that once Ollama is
     * up the model is asked again; not zero, so that an outage does not turn
     * every request into another wait for a connection that will be refused.
     */
    static final Duration UNAVAILABLE_LIFETIME = Duration.ofMinutes(1);

    private final Cache<String, ExplanationResult> results;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    /**
     * Runs between a cache miss and claiming the key: where defect 29's race
     * lives. A test sets it to finish a generation at exactly that moment,
     * which no amount of real concurrency could do reliably. Does nothing
     * otherwise.
     */
    volatile Runnable betweenMissAndClaim = () -> { };

    public ExplanationRequests(ExplanationWorkflow workflow, String modelName, Executor executor) {
        this(workflow, modelName, executor, Ticker.systemTicker());
    }

    /** With the cache's clock supplied, so a test can move time. */
    ExplanationRequests(ExplanationWorkflow workflow, String modelName, Executor executor, Ticker ticker) {
        this.workflow = workflow;
        this.modelName = modelName;
        this.executor = executor;
        this.results = Caffeine.newBuilder()
                .maximumSize(10_000)
                .ticker(ticker)
                .expireAfter(Expiry.<String, ExplanationResult>creating((key, result) ->
                        result.modelUnavailable() ? UNAVAILABLE_LIFETIME : LIFETIME))
                .build();
    }

    /** Starts generation if nothing is cached or in flight, and says which. */
    public Status request(UUID customerId, List<Evidence> evidence) {
        String key = key(customerId, evidence, PromptBuilder.PROMPT_VERSION, modelName);
        if (results.getIfPresent(key) != null) {
            return Status.READY;
        }
        betweenMissAndClaim.run();
        if (inFlight.add(key)) {
            executor.execute(() -> {
                try {
                    results.put(key, workflow.explain(customerId, evidence));
                } catch (RuntimeException e) {
                    // Nothing is cached, so the next request tries again.
                    log.error("Explanation generation failed for customer {}", customerId, e);
                } finally {
                    inFlight.remove(key);
                }
            });
        }
        return Status.PENDING;
    }

    /** The result, if generation has finished. */
    public Optional<ExplanationResult> ready(UUID customerId, List<Evidence> evidence) {
        return Optional.ofNullable(results.getIfPresent(
                key(customerId, evidence, PromptBuilder.PROMPT_VERSION, modelName)));
    }

    public static String key(UUID customerId, List<Evidence> evidence, String promptVersion, String modelName) {
        StringBuilder material = new StringBuilder();
        material.append(customerId).append('\n');
        for (Evidence item : evidence) {
            material.append(PromptBuilder.canonical(item)).append('\n');
        }
        material.append(promptVersion).append('\n').append(modelName);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(material.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required of every JVM", e);
        }
    }
}
