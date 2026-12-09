package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.Candidate;

import java.util.List;

/**
 * A way of proposing products.
 *
 * A source proposes and scores; it never decides. Which sources run, how
 * their results are combined, and what is finally shown are the
 * orchestrator's and the policy engine's, per CLAUDE.md section 1.
 *
 * Returning an empty list is normal, not a failure: BPR has nothing for a
 * customer its model never saw, and visual has nothing for a customer with no
 * profile. The orchestrator continues with whatever did return.
 */
public interface CandidateSource {

    Candidate.Source source();

    /** At most {@code request.limit()} candidates, best first, ranked from 1. */
    List<SourceCandidate> retrieve(RetrievalRequest request);
}
