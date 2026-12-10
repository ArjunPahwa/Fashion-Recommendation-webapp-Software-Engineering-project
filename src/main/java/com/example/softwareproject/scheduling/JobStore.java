package com.example.softwareproject.scheduling;

import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence for job definitions and runs.
 */
@Repository
public class JobStore {

    public Optional<JobDefinition> definition(String name) {
        throw new UnsupportedOperationException("not implemented");
    }

    public List<JobDefinition> definitions() {
        throw new UnsupportedOperationException("not implemented");
    }

    public Optional<JobRun> run(UUID id) {
        throw new UnsupportedOperationException("not implemented");
    }

    public List<JobRun> runs(String jobName) {
        throw new UnsupportedOperationException("not implemented");
    }

    public int heartbeat(UUID runId, Instant at) {
        throw new UnsupportedOperationException("not implemented");
    }
}
