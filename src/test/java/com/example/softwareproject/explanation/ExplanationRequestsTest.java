package com.example.softwareproject.explanation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.time.Duration;

import static com.example.softwareproject.explanation.ExplanationRequests.Status.PENDING;
import static com.example.softwareproject.explanation.ExplanationRequests.Status.READY;
import static com.example.softwareproject.explanation.Fixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The async and cache rows of section 9, with section 11.1's key.
 *
 * The executor is a queue the test drains by hand, so "pending" is a state
 * the test holds the system in rather than a race it hopes to win.
 */
class ExplanationRequestsTest {

    private static final UUID CUSTOMER = UUID.fromString("00000000-0000-0000-0000-00000000000c");

    private final Deque<Runnable> queued = new ArrayDeque<>();
    private final Executor manual = queued::add;
    private final AtomicInteger calls = new AtomicInteger();

    private final ExplanationModel model = new ExplanationModel() {
        @Override
        public String name() {
            return "test-model";
        }

        @Override
        public String generate(String prompt) {
            calls.incrementAndGet();
            return response(List.of(honest(top(), 1)));
        }
    };

    private final List<AttemptRecord> attempts = new java.util.ArrayList<>();

    private final ExplanationRequests requests =
            new ExplanationRequests(new ExplanationWorkflow(model, attempts::add), "test-model", manual);

    @Test
    @DisplayName("A first request is PENDING and returns without generating")
    void firstRequestIsPending() {
        assertEquals(PENDING, requests.request(CUSTOMER, List.of(top())));
        assertEquals(0, calls.get(), "generation happens off the request thread");
        assertTrue(requests.ready(CUSTOMER, List.of(top())).isEmpty());

        drain();

        assertEquals(READY, requests.request(CUSTOMER, List.of(top())));
        assertEquals(Explanation.Source.GENERATED,
                requests.ready(CUSTOMER, List.of(top())).orElseThrow().explanations().getFirst().source());
    }

    @Test
    @DisplayName("A second request while the first is in flight does not start another")
    void inFlightIsNotDuplicated() {
        requests.request(CUSTOMER, List.of(top()));
        requests.request(CUSTOMER, List.of(top()));

        assertEquals(1, queued.size());
    }

    @Test
    @DisplayName("Same inputs twice: the second is served from the cache")
    void sameInputsAreCached() {
        requests.request(CUSTOMER, List.of(top()));
        drain();
        requests.request(CUSTOMER, List.of(top()));
        drain();

        assertEquals(1, calls.get());
    }

    @Test
    @DisplayName("Evidence changed by a new purchase: a miss, and regenerated")
    void changedEvidenceIsAMiss() {
        requests.request(CUSTOMER, List.of(top()));
        drain();

        Evidence afterPurchase = evidence(TOP, "Vest top", "Black", 54, "Garment Upper body", 13,
                "Jersey Basic", 0, 4);
        assertEquals(PENDING, requests.request(CUSTOMER, List.of(afterPurchase)));
        drain();

        // Counted as generations (first attempts), not model calls: the
        // scripted model still answers with the old count, which the
        // validator rightly rejects and retries.
        assertEquals(2, attempts.stream().filter(attempt -> attempt.attempt() == 1).count());
    }

    @Test
    @DisplayName("Every part of the key matters: customer, order, evidence, prompt version, model")
    void everyKeyComponentMatters() {
        String base = ExplanationRequests.key(CUSTOMER, List.of(top(), other()), "v1", "m");

        assertEquals(base, ExplanationRequests.key(CUSTOMER, List.of(top(), other()), "v1", "m"));
        assertNotEquals(base, ExplanationRequests.key(UUID.randomUUID(), List.of(top(), other()), "v1", "m"));
        assertNotEquals(base, ExplanationRequests.key(CUSTOMER, List.of(other(), top()), "v1", "m"));
        assertNotEquals(base, ExplanationRequests.key(CUSTOMER, List.of(top(), other()), "v2", "m"),
                "a prompt version change is a miss");
        assertNotEquals(base, ExplanationRequests.key(CUSTOMER, List.of(top(), other()), "v1", "other-model"));
    }

    // ----------------------------------------------- short life when unavailable

    @Test
    @DisplayName("Templates made because the model was unreachable expire after a minute")
    void unavailableResultsExpireQuickly() {
        // explanation-validator.md section 11.5: in a demonstration where
        // Ollama starts late, the first customers' templates must not outlive
        // the outage by a day.
        AtomicLong nanos = new AtomicLong();
        ExplanationRequests requests = new ExplanationRequests(
                new ExplanationWorkflow(unreachable, attempts::add), "test-model", manual, nanos::get);

        requests.request(CUSTOMER, List.of(top()));
        drain();
        assertEquals(READY, requests.request(CUSTOMER, List.of(top())));

        nanos.addAndGet(Duration.ofSeconds(59).toNanos());
        assertEquals(READY, requests.request(CUSTOMER, List.of(top())), "still cached within the minute");

        nanos.addAndGet(Duration.ofSeconds(2).toNanos());
        assertEquals(PENDING, requests.request(CUSTOMER, List.of(top())),
                "after a minute the model is asked again");
    }

    @Test
    @DisplayName("Explanations the model did produce keep the full lifetime")
    void generatedResultsKeepTheirLifetime() {
        AtomicLong nanos = new AtomicLong();
        ExplanationRequests requests = new ExplanationRequests(
                new ExplanationWorkflow(model, attempts::add), "test-model", manual, nanos::get);

        requests.request(CUSTOMER, List.of(top()));
        drain();
        nanos.addAndGet(Duration.ofHours(23).toNanos());

        assertEquals(READY, requests.request(CUSTOMER, List.of(top())));
    }

    private final ExplanationModel unreachable = new ExplanationModel() {
        @Override
        public String name() {
            return "test-model";
        }

        @Override
        public String generate(String prompt) throws ModelUnavailableException {
            throw new ModelUnavailableException("connection refused", null);
        }
    };

    private void drain() {
        while (!queued.isEmpty()) {
            queued.removeFirst().run();
        }
    }
}
