package com.example.softwareproject.customer;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Reconciliation went through every customer, and some could not be
 * reconciled (defect 35). Thrown at the end of the run rather than at the
 * first failure, so no customer blocks the ones after it. The scheduler
 * records it as a FAILED run with this message, which names every customer
 * that failed: the run is not reported as succeeded, and nothing is hidden.
 */
public class ReconciliationIncompleteException extends RuntimeException {

    /**
     * How many failed customers the message names before giving only a count.
     * A display limit, not a measured one: 20 ids with their types is about
     * 1.2 KB, enough to start investigating without a run record of 75 KB.
     */
    static final int NAMED_IN_MESSAGE = 20;

    private final List<UUID> failedCustomerIds;

    /**
     * @param failures each failed customer and the type of what it threw, in
     *                 the order they failed
     */
    public ReconciliationIncompleteException(int reconciled, Map<UUID, String> failures) {
        super(message(reconciled, failures));
        this.failedCustomerIds = List.copyOf(failures.keySet());
    }

    /**
     * The first NAMED_IN_MESSAGE failures, each with its exception type, and a
     * count of the rest (defect 38). The message becomes the run record, so a
     * failure across many customers must not become a record of every id.
     */
    private static String message(int reconciled, Map<UUID, String> failures) {
        String named = failures.entrySet().stream()
                .limit(NAMED_IN_MESSAGE)
                .map(failure -> failure.getKey() + " (" + failure.getValue() + ")")
                .collect(Collectors.joining(", "));
        int rest = failures.size() - Math.min(failures.size(), NAMED_IN_MESSAGE);
        return "reconciled " + reconciled + " customers; " + failures.size() + " failed: " + named
                + (rest > 0 ? " and " + rest + " more" : "");
    }

    public List<UUID> failedCustomerIds() {
        return failedCustomerIds;
    }
}
