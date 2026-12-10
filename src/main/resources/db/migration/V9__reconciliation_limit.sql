-- PROFILE_RECONCILIATION's time limit, from its measurement after defect 26,
-- docs/measurements.md section 3.
--
-- Measured at commit b722017, on AC power in the performance profile, ten
-- runs over 2,000 customers: minimum 714 ms, median 813 ms, maximum
-- 1,097 ms. The author's rule, as in V6: ten times the measured maximum,
-- rounded up to a whole minute. 10.97 s rounds up to 1 minute.
--
-- V6's 4 minutes came from a maximum of 18,574 ms, measured when
-- reconciliation was one transaction. Per-customer transactions made it
-- about twenty times faster, so that limit was ten times too generous.
--
-- Only a row still at V6's value is changed, so a limit an administrator has
-- set is left alone.
UPDATE job_definition SET max_duration_ms = 60000
 WHERE name = 'PROFILE_RECONCILIATION' AND max_duration_ms = 240000;
