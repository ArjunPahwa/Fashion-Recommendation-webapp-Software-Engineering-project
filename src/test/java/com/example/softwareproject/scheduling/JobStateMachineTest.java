package com.example.softwareproject.scheduling;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static com.example.softwareproject.scheduling.JobStatus.*;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Section 2.1 of docs/design/scheduler.md, checked for every pair of states.
 *
 * CLAUDE.md section 4 asks for a test of every state transition. The cheapest
 * honest way to do that is to write the diagram down once as data and check
 * all hundred pairs against it, so that an edge added to or dropped from the
 * implementation fails here whichever one it is.
 */
class JobStateMachineTest {

    /** The diagram in section 2.1, transcribed. */
    private static final Map<JobStatus, Set<JobStatus>> DIAGRAM = Map.of(
            PENDING, EnumSet.of(BLOCKED, RUNNING),
            BLOCKED, EnumSet.of(PENDING),
            RUNNING, EnumSet.of(SUCCEEDED, FAILED, TIMED_OUT, ORPHANED, CANCELLED),
            FAILED, EnumSet.of(PENDING, FAILED_TERMINAL),
            TIMED_OUT, EnumSet.of(PENDING, FAILED_TERMINAL));

    @Test
    @DisplayName("Every pair of states is allowed exactly when the diagram has the edge")
    void everyPairMatchesTheDiagram() {
        int allowed = 0;
        for (JobStatus from : JobStatus.values()) {
            for (JobStatus to : JobStatus.values()) {
                boolean expected = DIAGRAM.getOrDefault(from, Set.of()).contains(to);
                assertEquals(expected, JobStateMachine.allows(from, to), from + " -> " + to);
                if (expected) {
                    allowed++;
                }
            }
        }
        assertEquals(12, allowed, "the diagram has twelve edges");
    }

    @Test
    @DisplayName("Nothing leaves SUCCEEDED")
    void succeededIsFinal() {
        for (JobStatus to : JobStatus.values()) {
            assertThrows(IllegalTransitionException.class,
                    () -> JobStateMachine.require(SUCCEEDED, to), "SUCCEEDED -> " + to);
        }
    }

    @Test
    @DisplayName("Nothing leaves FAILED_TERMINAL")
    void failedTerminalIsFinal() {
        for (JobStatus to : JobStatus.values()) {
            assertThrows(IllegalTransitionException.class,
                    () -> JobStateMachine.require(FAILED_TERMINAL, to), "FAILED_TERMINAL -> " + to);
        }
    }

    @Test
    @DisplayName("An allowed transition passes require")
    void allowedTransitionPasses() {
        assertDoesNotThrow(() -> JobStateMachine.require(RUNNING, SUCCEEDED));
    }

    @Test
    @DisplayName("Terminal states have no outgoing edge, and the active states are the indexed ones")
    void terminalAndActiveSetsMatchTheDesign() {
        for (JobStatus status : JobStatus.values()) {
            assertEquals(!DIAGRAM.containsKey(status), status.isTerminal(),
                    status + " is terminal exactly when nothing leaves it");
        }
        // The partial unique index in section 3 covers exactly these three.
        for (JobStatus status : JobStatus.values()) {
            assertEquals(EnumSet.of(PENDING, BLOCKED, RUNNING).contains(status),
                    status.isActive(), status.toString());
        }
    }
}
