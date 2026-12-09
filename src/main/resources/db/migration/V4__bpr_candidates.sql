-- Precomputed BPR candidates from the research pipeline.
--
-- Matrix factorisation produces a ranked list per customer offline; a request
-- only reads it. That is the offline/online split proposal section 6 states,
-- and it is why there is no inference service: there is nothing to infer at
-- request time.
--
-- The customer is referenced by this application's own key, not by the
-- dataset's identifier. The import resolves one to the other through
-- customer.source_customer_id, so the dataset's identifier never becomes a
-- key here.
--
-- There are no rows at all for a customer the model never saw, which is every
-- account registered through the application. That is the cold-start
-- limitation of matrix factorisation, left visible rather than papered over:
-- the source returns nothing and the orchestrator continues with the others.

CREATE TABLE bpr_candidate (
    customer_id UUID             NOT NULL REFERENCES customer (id) ON DELETE CASCADE,
    product_id  TEXT             NOT NULL REFERENCES product (id)  ON DELETE CASCADE,
    source_rank INT              NOT NULL,
    score       DOUBLE PRECISION NOT NULL,
    PRIMARY KEY (customer_id, product_id),
    CONSTRAINT bpr_candidate_rank_positive CHECK (source_rank >= 1)
);

-- Two candidates cannot share a rank for one customer. Without this a
-- half-finished import could leave an order that is not an order, and the
-- source would return results whose sequence depended on the query plan.
CREATE UNIQUE INDEX bpr_candidate_customer_rank
    ON bpr_candidate (customer_id, source_rank);
