-- Defect 32: where an interaction row came from. A re-import replaced every
-- interaction of an imported customer, so the demonstration account's likes
-- and wishlist were deleted on each CUSTOMER_IMPORT run, which can now be
-- scheduled (it is seeded disabled). The
-- author's decision: fix it by provenance, not by special-casing the demo
-- account. The importer deletes and replaces only IMPORTED rows; what a
-- customer did in the application is LIVE and is never touched by an import.
--
-- Backfill: this migration cannot infer provenance, only declare it.
-- Provenance was never recorded, and nothing in a row recovers it:
--   - kind does not, because a live interaction can be any kind, purchases
--     included;
--   - occurred_at does not, because scripts/build_fixtures.py rebases every
--     imported date forward so that the dataset's last day (2020-09-22)
--     becomes the day the fixtures were built, 2,268 days later on
--     2026-12-08. It does so in order that time decay has something to work
--     on. Imported rows therefore carry recent timestamps, on the same
--     timeline as live ones, and no date rule could separate them.
-- So the rule is declared: every existing row of an imported customer is
-- IMPORTED, and every other row is LIVE. The author confirmed it.
--
-- The consequence is bounded and stated: the demonstration account's likes,
-- wishlist entries and in-application purchases made before this migration
-- are declared IMPORTED, and are replaced at the next import. That is what
-- would have happened to them without the migration, so no row is worse off.
-- Every row written after it carries its real source.
ALTER TABLE interaction ADD COLUMN source TEXT;

UPDATE interaction i
   SET source = CASE
       WHEN EXISTS (SELECT 1 FROM customer c
                     WHERE c.id = i.customer_id AND c.source_customer_id IS NOT NULL)
       THEN 'IMPORTED' ELSE 'LIVE' END;

ALTER TABLE interaction
    ALTER COLUMN source SET NOT NULL,
    ADD CONSTRAINT interaction_source_valid CHECK (source IN ('IMPORTED', 'LIVE'));
