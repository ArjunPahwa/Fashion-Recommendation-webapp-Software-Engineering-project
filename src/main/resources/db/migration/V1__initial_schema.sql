-- Initial schema.
-- Reconciled from the DDL fragments in docs/design/.
-- Scope follows docs/process/delivery-plan.md: the scheduler tables are
-- omitted because the scheduler is specified but not implemented this cycle.

-- ---------------------------------------------------------------------------
-- Accounts
-- ---------------------------------------------------------------------------

CREATE TABLE customer (
    id                  UUID         PRIMARY KEY,
    email               TEXT         NOT NULL,
    password_hash       TEXT         NOT NULL,
    role                TEXT         NOT NULL,
    -- Set for customers imported from the research dataset, null for accounts
    -- registered through the application. Lets imported interaction history
    -- join to an account without reusing the dataset identifier as a key.
    source_customer_id  TEXT,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT customer_role_valid CHECK (role IN ('CUSTOMER', 'ADMIN'))
);

CREATE UNIQUE INDEX customer_email_key
    ON customer (lower(email));

CREATE UNIQUE INDEX customer_source_id_key
    ON customer (source_customer_id)
    WHERE source_customer_id IS NOT NULL;

-- ---------------------------------------------------------------------------
-- Catalogue
-- ---------------------------------------------------------------------------

CREATE TABLE product (
    -- The dataset's zero-padded 10-character article id.
    id                 TEXT         PRIMARY KEY,
    name               TEXT         NOT NULL,
    product_type       TEXT,
    product_group      TEXT,
    colour_group       TEXT,
    department         TEXT,
    detail_description TEXT,
    available          BOOLEAN      NOT NULL DEFAULT true,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Attributes are nullable on purpose: the source metadata has gaps, and the
-- policy engine specifies that a condition on a null attribute evaluates
-- false rather than throwing.

CREATE INDEX product_group_idx    ON product (product_group) WHERE available;
CREATE INDEX product_type_idx     ON product (product_type)  WHERE available;
CREATE INDEX product_available_idx ON product (available);

-- ---------------------------------------------------------------------------
-- Interactions
-- ---------------------------------------------------------------------------

CREATE TABLE interaction (
    id          BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    customer_id UUID         NOT NULL REFERENCES customer (id) ON DELETE CASCADE,
    product_id  TEXT         NOT NULL REFERENCES product (id)  ON DELETE CASCADE,
    kind        TEXT         NOT NULL,
    occurred_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT interaction_kind_valid
        CHECK (kind IN ('VIEW', 'LIKE', 'WISHLIST', 'PURCHASE'))
);

CREATE INDEX interaction_customer_idx
    ON interaction (customer_id, occurred_at DESC);

CREATE INDEX interaction_product_idx
    ON interaction (product_id);

-- Used by the evidence builder: counts of a customer's purchases carrying a
-- given product attribute.
CREATE INDEX interaction_customer_purchase_idx
    ON interaction (customer_id, product_id)
    WHERE kind = 'PURCHASE';

-- ---------------------------------------------------------------------------
-- Customer profile
-- ---------------------------------------------------------------------------

CREATE TABLE customer_profile (
    customer_id       UUID         PRIMARY KEY
                                   REFERENCES customer (id) ON DELETE CASCADE,
    -- 768-dimensional ViT-B/16 embedding average, L2-normalised.
    -- REAL[] rather than bytea so the value is inspectable in psql; 2,000
    -- customers at 768 floats is about 6 MB, which does not justify packing.
    vector            REAL[]       NOT NULL,
    interaction_count INT          NOT NULL DEFAULT 0,
    last_updated      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT customer_profile_dim CHECK (array_length(vector, 1) = 768)
);

-- ---------------------------------------------------------------------------
-- Policies
-- ---------------------------------------------------------------------------

CREATE TABLE policy (
    id         TEXT         PRIMARY KEY,
    name       TEXT         NOT NULL,
    scope      TEXT         NOT NULL,
    type       TEXT         NOT NULL,
    priority   INT          NOT NULL,
    -- New policies are inert until an administrator enables them.
    enabled    BOOLEAN      NOT NULL DEFAULT false,
    definition JSONB        NOT NULL,
    version    INT          NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT policy_scope_valid
        CHECK (scope IN ('PRE_RETRIEVAL', 'CANDIDATE', 'POST_RANKING')),
    CONSTRAINT policy_type_valid
        CHECK (type IN ('HARD', 'SOFT'))
);

-- Matches the engine's selection and ordering: enabled policies of one scope,
-- already sorted by the (priority, id) order that determinism depends on.
CREATE INDEX policy_evaluation_idx
    ON policy (scope, enabled, priority, id);

-- ---------------------------------------------------------------------------
-- Recommendations and attribution
-- ---------------------------------------------------------------------------

CREATE TABLE recommendation (
    id           UUID         PRIMARY KEY,
    customer_id  UUID         NOT NULL REFERENCES customer (id) ON DELETE CASCADE,
    request_type TEXT         NOT NULL,
    degraded     BOOLEAN      NOT NULL DEFAULT false,
    reason       TEXT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT recommendation_request_type_valid
        CHECK (request_type IN ('HOMEPAGE', 'SIMILAR_ITEM', 'WISHLIST'))
);

CREATE INDEX recommendation_customer_idx
    ON recommendation (customer_id, created_at DESC);

CREATE TABLE recommendation_item (
    recommendation_id UUID             NOT NULL
                                       REFERENCES recommendation (id) ON DELETE CASCADE,
    product_id        TEXT             NOT NULL REFERENCES product (id),
    rank              INT              NOT NULL,
    base_score        DOUBLE PRECISION NOT NULL,
    final_score       DOUBLE PRECISION NOT NULL,
    -- Sources that produced this candidate, preserving provenance.
    sources           TEXT[]           NOT NULL,
    PRIMARY KEY (recommendation_id, product_id),
    CONSTRAINT recommendation_item_rank_positive CHECK (rank >= 1)
);

-- Every policy that affected a recommendation. The engine specification
-- requires that no policy may change output without writing a row here.
CREATE TABLE policy_application (
    recommendation_id UUID             NOT NULL
                                       REFERENCES recommendation (id) ON DELETE CASCADE,
    product_id        TEXT             NOT NULL,
    policy_id         TEXT             NOT NULL,
    effect            TEXT             NOT NULL,
    value             DOUBLE PRECISION,
    CONSTRAINT policy_application_effect_valid
        CHECK (effect IN ('EXCLUDED', 'BOOSTED', 'PENALIZED',
                          'SOURCE_ENABLED', 'SOURCE_DISABLED',
                          'CAPPED', 'OVERRIDDEN'))
);

CREATE INDEX policy_application_recommendation_idx
    ON policy_application (recommendation_id);

CREATE INDEX policy_application_policy_idx
    ON policy_application (policy_id);

-- policy_id is deliberately NOT a foreign key: attribution must survive the
-- deletion of a policy, otherwise the audit trail of past recommendations
-- changes retroactively.

-- ---------------------------------------------------------------------------
-- Orchestrator diagnosis
-- ---------------------------------------------------------------------------

CREATE TABLE workflow_run (
    id                UUID         PRIMARY KEY,
    recommendation_id UUID         REFERENCES recommendation (id) ON DELETE SET NULL,
    customer_id       UUID         NOT NULL,
    started_at        TIMESTAMPTZ  NOT NULL,
    total_ms          INT          NOT NULL,
    degraded          BOOLEAN      NOT NULL,
    reason            TEXT,
    sources_enabled   TEXT[]       NOT NULL,
    sources_used      TEXT[]       NOT NULL,
    candidate_count   INT          NOT NULL
);

CREATE INDEX workflow_run_started_idx ON workflow_run (started_at DESC);

CREATE TABLE workflow_source_result (
    run_id     UUID NOT NULL REFERENCES workflow_run (id) ON DELETE CASCADE,
    source     TEXT NOT NULL,
    outcome    TEXT NOT NULL,
    item_count INT,
    latency_ms INT,
    message    TEXT,
    CONSTRAINT workflow_source_outcome_valid
        CHECK (outcome IN ('OK', 'TIMEOUT', 'ERROR', 'EMPTY', 'SKIPPED'))
);

CREATE INDEX workflow_source_result_run_idx
    ON workflow_source_result (run_id);

-- ---------------------------------------------------------------------------
-- Explanations
-- ---------------------------------------------------------------------------

CREATE TABLE explanation (
    recommendation_id UUID         NOT NULL
                                   REFERENCES recommendation (id) ON DELETE CASCADE,
    product_id        TEXT         NOT NULL,
    text              TEXT         NOT NULL,
    -- GENERATED means it passed validation; TEMPLATE means it was built
    -- deterministically from evidence after validation failed.
    source            TEXT         NOT NULL,
    attempts          INT          NOT NULL DEFAULT 1,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (recommendation_id, product_id),
    CONSTRAINT explanation_source_valid
        CHECK (source IN ('GENERATED', 'TEMPLATE'))
);

-- Per-attempt validation outcomes. This is the measured evidence of whether
-- the model respected the evidence constraints, which the project brief asks
-- for directly.
CREATE TABLE explanation_attempt (
    id             UUID         PRIMARY KEY,
    customer_id    UUID         NOT NULL,
    product_id     TEXT         NOT NULL,
    attempt        INT          NOT NULL,
    outcome        TEXT         NOT NULL,
    violations     TEXT[],
    latency_ms     INT,
    model_name     TEXT         NOT NULL,
    prompt_version TEXT         NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT explanation_attempt_outcome_valid
        CHECK (outcome IN ('VALID', 'INVALID', 'MALFORMED', 'TIMEOUT'))
);

CREATE INDEX explanation_attempt_outcome_idx
    ON explanation_attempt (outcome, created_at DESC);
