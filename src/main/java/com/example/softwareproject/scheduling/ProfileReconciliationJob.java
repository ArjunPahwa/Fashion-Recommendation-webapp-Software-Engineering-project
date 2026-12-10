package com.example.softwareproject.scheduling;

import com.example.softwareproject.customer.CustomerActivityService;
import org.springframework.stereotype.Component;

/**
 * Recomputes every stored profile at the current time (section 11.2).
 *
 * No dependency: its precondition is product vectors in memory, and without
 * them the recompute throws "No catalogue has been imported yet", which is a
 * failed attempt with that message and goes through the normal retries.
 */
@Component
class ProfileReconciliationJob implements Job {

    private final CustomerActivityService activity;

    ProfileReconciliationJob(CustomerActivityService activity) {
        this.activity = activity;
    }

    @Override
    public String name() {
        return "PROFILE_RECONCILIATION";
    }

    @Override
    public int run() {
        return activity.reconcileProfiles();
    }
}
