-- Defect 32: where an interaction row came from. A re-import replaced every
-- interaction of an imported customer, so the demonstration account's likes
-- and wishlist were deleted on each CUSTOMER_IMPORT run, now on a timer. The
-- author's decision: fix it by provenance, not by special-casing the demo
-- account. The importer deletes and replaces only IMPORTED rows; what a
-- customer did in the application is LIVE and is never touched by an import.
--
-- Backfill: provenance was never recorded, and no rule recovers it exactly,
-- because a live interaction can be any kind, purchases included. Every
-- existing row of an imported customer is taken as IMPORTED and every other
-- row as LIVE. A live row the demo account made before this migration is
-- therefore replaced at the next import, which is what happened to it before
-- the migration too; no row is worse off.
ALTER TABLE interaction ADD COLUMN source TEXT;

UPDATE interaction i
   SET source = CASE
       WHEN EXISTS (SELECT 1 FROM customer c
                     WHERE c.id = i.customer_id AND c.source_customer_id IS NOT NULL)
       THEN 'IMPORTED' ELSE 'LIVE' END;

ALTER TABLE interaction
    ALTER COLUMN source SET NOT NULL,
    ADD CONSTRAINT interaction_source_valid CHECK (source IN ('IMPORTED', 'LIVE'));
