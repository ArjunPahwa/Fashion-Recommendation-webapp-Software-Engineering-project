package com.example.softwareproject.scheduling;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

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
        // Each job has at most one dependency, so depth-first search reduces
        // to following a chain. Starting points are visited in sorted order
        // so the cycle reported for a given configuration is always the same.
        Set<String> cleared = new HashSet<>();
        for (String start : new TreeSet<>(dependsOn.keySet())) {
            List<String> path = new ArrayList<>();
            String current = start;
            while (current != null && !cleared.contains(current)) {
                int seen = path.indexOf(current);
                if (seen >= 0) {
                    List<String> cycle = new ArrayList<>(path.subList(seen, path.size()));
                    cycle.add(current);
                    return Optional.of(List.copyOf(cycle));
                }
                path.add(current);
                current = dependsOn.get(current);
            }
            cleared.addAll(path);
        }
        return Optional.empty();
    }
}
