-- Job scheduler: docs/design/scheduler.md sections 8 and 11.
--
-- The definitions are configuration (schedule, enablement, retry, dependency);
-- the work each one does is code, in a Job implementation of the same name.

CREATE TABLE job_definition (
    name              TEXT PRIMARY KEY,
    cron_expression   TEXT,
    enabled           BOOLEAN     NOT NULL DEFAULT false,
    depends_on        TEXT        REFERENCES job_definition (name),
    max_attempts      INT         NOT NULL DEFAULT 3,
    backoff_seconds   INT         NOT NULL DEFAULT 60,
    max_duration_ms   INT         NOT NULL,
    last_succeeded_at TIMESTAMPTZ,
    version           INT         NOT NULL DEFAULT 0,
    CONSTRAINT job_definition_attempts_positive CHECK (max_attempts >= 1),
    CONSTRAINT job_definition_backoff_not_negative CHECK (backoff_seconds >= 0),
    CONSTRAINT job_definition_duration_positive CHECK (max_duration_ms >= 1),
    -- A self-dependency is the one cycle a row can express on its own, so it
    -- is refused here as well as by the application's cycle check.
    CONSTRAINT job_definition_not_self_dependent CHECK (depends_on IS DISTINCT FROM name)
);

CREATE TABLE job_run (
    id              UUID PRIMARY KEY,
    job_name        TEXT        NOT NULL REFERENCES job_definition (name),
    status          TEXT        NOT NULL,
    attempt         INT         NOT NULL DEFAULT 1,
    trigger_type    TEXT        NOT NULL,
    triggered_by    TEXT,
    queued_at       TIMESTAMPTZ NOT NULL,
    started_at      TIMESTAMPTZ,
    finished_at     TIMESTAMPTZ,
    heartbeat_at    TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ,
    reason          TEXT,
    message         TEXT,
    items_processed INT,
    CONSTRAINT job_run_status_valid CHECK (status IN (
        'PENDING', 'BLOCKED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'FAILED_TERMINAL',
        'TIMED_OUT', 'ORPHANED', 'SKIPPED', 'CANCELLED')),
    CONSTRAINT job_run_trigger_valid CHECK (trigger_type IN ('SCHEDULED', 'MANUAL')),
    CONSTRAINT job_run_attempt_positive CHECK (attempt >= 1)
);

-- Duplicate-run prevention, section 3. A partial unique index cannot be raced
-- the way a check followed by an insert can.
CREATE UNIQUE INDEX job_run_one_active
    ON job_run (job_name)
    WHERE status IN ('PENDING', 'BLOCKED', 'RUNNING');

CREATE INDEX job_run_history ON job_run (job_name, queued_at DESC);

-- The three jobs of section 11.1, disabled and unscheduled: a newly deployed
-- job does not start running until an administrator says so. The durations
-- are the provisional values of section 11.5, owed a measurement.
INSERT INTO job_definition (name, depends_on, max_duration_ms) VALUES
    ('CATALOGUE_IMPORT',       NULL,               300000),
    ('CUSTOMER_IMPORT',        'CATALOGUE_IMPORT', 600000),
    ('PROFILE_RECONCILIATION', NULL,               600000);
