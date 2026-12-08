package com.example.softwareproject.orchestration;

import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.policy.Candidate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The most purchased products in the catalogue.
 *
 * Reads product.purchase_count, which migration V2 added as a precomputed
 * aggregate over the whole dataset rather than over the rows this application
 * holds. Counting the interaction table instead would measure popularity
 * among two thousand imported customers, which is a far weaker signal and not
 * what this source is supposed to mean.
 *
 * It proposes unavailable and already-purchased products too. Excluding those
 * is a hard constraint in proposal section 5.1, which means a policy; a
 * source that filtered here would move a recommendation decision out of the
 * engine and make it unchangeable without a deployment.
 *
 * Story S-29.
 */
@Component
public class PopularityCandidateSource implements CandidateSource {

    private final CatalogQueries catalogue;

    PopularityCandidateSource(CatalogQueries catalogue) {
        this.catalogue = catalogue;
    }

    @Override
    public Candidate.Source source() {
        return Candidate.Source.POPULARITY;
    }

    @Override
    public List<SourceCandidate> retrieve(RetrievalRequest request) {
        throw new UnsupportedOperationException("not implemented yet");
    }
}
