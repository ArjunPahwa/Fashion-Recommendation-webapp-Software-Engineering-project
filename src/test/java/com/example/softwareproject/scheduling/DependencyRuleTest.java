package com.example.softwareproject.scheduling;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sections 4.1 and 4.2 of docs/design/scheduler.md: when a dependency is
 * satisfied, and which configurations are refused.
 */
class DependencyRuleTest {

    private static final Instant EARLIER = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant LATER = Instant.parse("2026-12-02T00:00:00Z");

    // ------------------------------------------------------------ section 4.1

    @Test
    @DisplayName("A dependency that never succeeded is not satisfied")
    void dependencyNeverSucceeded() {
        assertFalse(DependencyRule.isSatisfied(null, null));
        assertFalse(DependencyRule.isSatisfied(null, LATER));
    }

    @Test
    @DisplayName("A dependency that succeeded before this job last did is not satisfied")
    void dependencyOlderThanOwnSuccess() {
        // The naive rule would pass this: the import of customers would run
        // against a catalogue it had already been run against.
        assertFalse(DependencyRule.isSatisfied(EARLIER, LATER));
    }

    @Test
    @DisplayName("A dependency that succeeded at the same instant is not satisfied")
    void dependencySameInstant() {
        // "Since", strictly: a tie is not evidence of new input.
        assertFalse(DependencyRule.isSatisfied(LATER, LATER));
    }

    @Test
    @DisplayName("A dependency that succeeded after this job last did is satisfied")
    void dependencyNewerThanOwnSuccess() {
        assertTrue(DependencyRule.isSatisfied(LATER, EARLIER));
    }

    @Test
    @DisplayName("A job that never succeeded runs after any successful dependency run")
    void neverSucceededAndDependencyDidOnce() {
        assertTrue(DependencyRule.isSatisfied(EARLIER, null));
    }

    // ------------------------------------------------------------ section 4.2

    @Test
    @DisplayName("A two-job cycle is found")
    void cycleIsFound() {
        Map<String, String> graph = new HashMap<>();
        graph.put("A", "B");
        graph.put("B", "A");

        Optional<List<String>> cycle = DependencyGraph.findCycle(graph);

        assertTrue(cycle.isPresent());
        assertEquals(cycle.get().getFirst(), cycle.get().getLast(),
                "a cycle is reported as a closed path: " + cycle.get());
        assertTrue(cycle.get().containsAll(List.of("A", "B")));
    }

    @Test
    @DisplayName("A longer cycle behind an acyclic job is found")
    void longerCycleIsFound() {
        Map<String, String> graph = new HashMap<>();
        graph.put("ENTRY", "A");
        graph.put("A", "B");
        graph.put("B", "C");
        graph.put("C", "A");

        assertTrue(DependencyGraph.findCycle(graph).isPresent());
    }

    @Test
    @DisplayName("A self-dependency is a cycle")
    void selfDependencyIsACycle() {
        assertEquals(Optional.of(List.of("A", "A")),
                DependencyGraph.findCycle(Map.of("A", "A")));
    }

    @Test
    @DisplayName("The configured chain has no cycle")
    void chainHasNoCycle() {
        Map<String, String> graph = new HashMap<>();
        graph.put("CATALOGUE_IMPORT", null);
        graph.put("CUSTOMER_IMPORT", "CATALOGUE_IMPORT");
        graph.put("PROFILE_RECONCILIATION", null);

        assertEquals(Optional.empty(), DependencyGraph.findCycle(graph));
    }

    @Test
    @DisplayName("A dependency on a job outside the map is not a cycle")
    void danglingDependencyIsNotACycle() {
        // Whether the named job exists is a separate check, made by whoever
        // saves the configuration; this class answers one question.
        assertEquals(Optional.empty(), DependencyGraph.findCycle(Map.of("A", "MISSING")));
    }
}
