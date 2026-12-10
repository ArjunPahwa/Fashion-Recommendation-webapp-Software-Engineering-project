package com.example.softwareproject.customer;

import java.util.List;
import java.util.UUID;

/**
 * Reconciliation went through every customer, and some could not be
 * reconciled (defect 35). Thrown at the end of the run rather than at the
 * first failure, so no customer blocks the ones after it. The scheduler
 * records it as a FAILED run with this message, which names every customer
 * that failed: the run is not reported as succeeded, and nothing is hidden.
 */
public class ReconciliationIncompleteException extends RuntimeException {

    private final List<UUID> failedCustomerIds;

    public ReconciliationIncompleteException(int reconciled, List<UUID> failedCustomerIds) {
        super("reconciled " + reconciled + " customers; " + failedCustomerIds.size()
                + " failed: " + failedCustomerIds);
        this.failedCustomerIds = List.copyOf(failedCustomerIds);
    }

    public List<UUID> failedCustomerIds() {
        return failedCustomerIds;
    }
}
