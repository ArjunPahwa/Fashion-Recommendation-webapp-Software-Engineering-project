package com.example.softwareproject.orchestration;

import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.policy.Candidate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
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
        if (request.limit() <= 0) {
            return List.of();
        }
        List<CatalogQueries.PopularProduct> popular =
                catalogue.mostPurchased(request.limit());

        List<SourceCandidate> candidates = new ArrayList<>(popular.size());
        for (int position = 0; position < popular.size(); position++) {
            CatalogQueries.PopularProduct product = popular.get(position);
            // The score is the raw purchase count, which is unbounded and not
            // comparable with a cosine or a BPR score. That is precisely why
            // the fusion works on rank; the score travels so that
            // candidate.source_score is available to policies.
            candidates.add(new SourceCandidate(
                    product.id(), position + 1, product.purchaseCount()));
        }
        return List.copyOf(candidates);
    }
}
