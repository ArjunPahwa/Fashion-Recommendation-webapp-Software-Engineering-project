package com.example.softwareproject.orchestration;

import com.example.softwareproject.catalog.ProductVectors;

import java.util.UUID;

/**
 * What a candidate source is given.
 *
 * Every source receives the same request and takes what it needs: popularity
 * uses only the limit, visual needs the profile vector and the catalogue's
 * embeddings, BPR needs the customer id. A source-specific request type per
 * source would make the orchestrator know which source needs what, which is
 * the knowledge it exists to avoid having.
 *
 * profileVector is null for a customer who has no profile yet — a new account
 * before onboarding. Sources that need one return nothing rather than
 * inventing a query.
 */
public record RetrievalRequest(
        UUID customerId, float[] profileVector, ProductVectors vectors, int limit) {

    /** For sources and tests that do not need a customer id. */
    public RetrievalRequest(float[] profileVector, ProductVectors vectors, int limit) {
        this(null, profileVector, vectors, limit);
    }
}
