package com.example.softwareproject.customer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Defect 38: what a reconciliation with failures says in its run record. */
class ReconciliationIncompleteExceptionTest {

    @Test
    @DisplayName("Each failed customer is named with the type of what it threw")
    void namesEachFailureWithItsType() {
        UUID id = UUID.randomUUID();

        String message = new ReconciliationIncompleteException(5,
                Map.of(id, "DataAccessResourceFailureException")).getMessage();

        assertTrue(message.contains(id + " (DataAccessResourceFailureException)"), message);
    }

    @Test
    @DisplayName("Past the cap, the message gives the first ids and the total, not every id")
    void capsTheMessage() {
        Map<UUID, String> failures = new LinkedHashMap<>();
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 2_000; i++) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            failures.put(id, "IllegalStateException");
        }

        ReconciliationIncompleteException incomplete = new ReconciliationIncompleteException(0, failures);
        String message = incomplete.getMessage();

        int cap = ReconciliationIncompleteException.NAMED_IN_MESSAGE;
        assertTrue(message.contains(ids.get(cap - 1).toString()), "the last id within the cap is missing");
        assertFalse(message.contains(ids.get(cap).toString()), "an id past the cap is in the message");
        assertTrue(message.contains("2000 failed"), message);
        assertTrue(message.contains((2_000 - cap) + " more"), message);
        assertTrue(message.length() < 3_000, "message is " + message.length() + " characters");
        assertEquals(ids, incomplete.failedCustomerIds(), "the exception itself still holds every id");
    }
}
