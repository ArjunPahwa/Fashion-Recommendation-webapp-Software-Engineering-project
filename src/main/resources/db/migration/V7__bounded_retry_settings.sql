-- Defect 25: retry settings are bounded, by the author's decision. The
-- backoff is backoff_seconds x 2^(attempt - 1), computed as a shift, and
-- without bounds it overflowed past about sixty attempts, making the retry
-- immediate. At these limits the last wait is 3600 x 2^8 s, about 10.7 days.
--
-- The same limits are on the API request and on RetryPolicy; this is the one
-- that also covers a row written by hand.
ALTER TABLE job_definition
    ADD CONSTRAINT job_definition_attempts_bounded CHECK (max_attempts <= 10),
    ADD CONSTRAINT job_definition_backoff_bounded CHECK (backoff_seconds <= 3600);
