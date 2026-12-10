-- Job time limits from measurement, docs/measurements.md section 3.
--
-- The author's rule: ten times the largest of ten measured run times, rounded
-- up to a whole minute. Observed maxima were 0.37 s, 3.4 s and 18.6 s, so the
-- limits are 1, 1 and 4 minutes. The margin covers what the measurement did
-- not: a first import into an empty database, and a busy machine.
--
-- Only rows still at the V5 seed are changed, so a limit an administrator has
-- already set is left alone.
UPDATE job_definition SET max_duration_ms = 60000
 WHERE name = 'CATALOGUE_IMPORT' AND max_duration_ms = 300000;
UPDATE job_definition SET max_duration_ms = 60000
 WHERE name = 'CUSTOMER_IMPORT' AND max_duration_ms = 600000;
UPDATE job_definition SET max_duration_ms = 240000
 WHERE name = 'PROFILE_RECONCILIATION' AND max_duration_ms = 600000;
