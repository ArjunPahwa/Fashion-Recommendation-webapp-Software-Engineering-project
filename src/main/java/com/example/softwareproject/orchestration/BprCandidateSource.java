package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.Candidate;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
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
        if (request.customerId() == null || request.limit() <= 0) {
            return List.of();
        }
        List<BprCandidate> stored = repository.findByCustomerIdOrderBySourceRankAsc(
                request.customerId(), PageRequest.of(0, request.limit()));

        List<SourceCandidate> candidates = new ArrayList<>(stored.size());
        for (int position = 0; position < stored.size(); position++) {
            // The returned rank is the position among candidates this
            // application can actually show, not the rank the model stored.
            // They differ only when a product has left the catalogue since
            // the lists were generated, and then contiguous ranks are the
            // right input to a fusion that works on rank: a gap would
            // penalise everything below a product nobody can be shown.
            // The stored score is passed through untouched.
            candidates.add(new SourceCandidate(
                    stored.get(position).getProductId(),
                    position + 1,
                    stored.get(position).getScore()));
        }
        return List.copyOf(candidates);
    }
}
