package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.Candidate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Candidates the BPR model produced for this customer, offline.
 *
 * A lookup, not inference. The research pipeline wrote a ranked list per
 * customer and the request reads it, which is the offline/online split
 * proposal section 6 states.
 *
 * Two consequences are left visible rather than engineered around. The
 * pipeline wrote the top ten per customer, so this source contributes at most
 * ten where the others contribute the full pool. And it returns nothing at
 * all for a customer the model never saw — every account registered through
 * the application — because matrix factorisation has no factors for one.
 *
 * Story S-29.
 */
@Component
public class BprCandidateSource implements CandidateSource {

    private final BprCandidateRepository repository;

    BprCandidateSource(BprCandidateRepository repository) {
        this.repository = repository;
    }

    @Override
    public Candidate.Source source() {
        return Candidate.Source.BPR;
    }

    @Override
    public List<SourceCandidate> retrieve(RetrievalRequest request) {
        throw new UnsupportedOperationException("not implemented yet");
    }
}
