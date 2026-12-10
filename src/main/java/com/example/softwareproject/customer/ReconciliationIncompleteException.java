package com.example.softwareproject.customer;

import java.util.List;
import java.util.Map;
import java.util.UUID;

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
     *                 the order they failed. Not yet capped or typed in the
     *                 message: defect 38's failing tests come first.
     */
    public ReconciliationIncompleteException(int reconciled, Map<UUID, String> failures) {
        super("reconciled " + reconciled + " customers; " + failures.size()
                + " failed: " + List.copyOf(failures.keySet()));
        this.failedCustomerIds = List.copyOf(failures.keySet());
    }

    public List<UUID> failedCustomerIds() {
        return failedCustomerIds;
    }
}
