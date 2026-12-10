package com.example.softwareproject.scheduling;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Cycle detection over job dependencies: scheduler.md section 4.2.
 */
public final class DependencyGraph {

    private DependencyGraph() {
    }

    /**
     * @param dependsOn each job's single dependency; a job with none maps to null
     * @return the first cycle found, as a path that starts and ends on the same job
     */
    public static Optional<List<String>> findCycle(Map<String, String> dependsOn) {
        throw new UnsupportedOperationException("not implemented");
    }
}
