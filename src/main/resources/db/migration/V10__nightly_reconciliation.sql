-- PROFILE_RECONCILIATION runs nightly at 03:00 UTC, enabled from the first
-- start, by the author's decision. Cron expressions are read in UTC, the
-- zone of the scheduler's own clock (JobTimers.trigger).
--
-- The rule for which jobs are seeded enabled, restated by what a job does
-- rather than as an exception to V5 (CLAUDE.md section 3a):
--   - a job that replaces or destroys data is seeded disabled and waits for
--     a person. CATALOGUE_IMPORT and CUSTOMER_IMPORT stay disabled, with no
--     schedule;
--   - an idempotent maintenance job may be seeded enabled. Reconciliation
--     recomputes every profile from the stored history; running it twice
--     gives the same result as running it once.
-- V5's comment says every job is seeded disabled until an administrator says
-- so. This rule supersedes it. V5 itself is not edited: it has been applied to
-- every existing database, and changing its text would change its checksum.
--
-- Why nightly: one run takes 1,097 ms at its measured maximum
-- (docs/measurements.md section 3), and profile drift matters over days, not
-- hours.
--
-- Only a row still as V5 seeded it is changed, so a schedule an administrator
-- has already set is left alone.
UPDATE job_definition
   SET enabled = true, cron_expression = '0 0 3 * * *'
 WHERE name = 'PROFILE_RECONCILIATION' AND enabled = false AND cron_expression IS NULL;
