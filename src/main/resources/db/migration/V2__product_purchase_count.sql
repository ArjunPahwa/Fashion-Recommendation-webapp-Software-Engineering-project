-- Popularity as a product attribute.
--
-- The dataset holds 12.7 million purchases of these 4,982 articles across 1.37
-- million customers, but the application imports only 2,000 customers and
-- their 36,527 purchases. Counting the interaction table would therefore
-- measure popularity among the sample rather than in the catalogue, which is a
-- much weaker signal and not what the POPULARITY source is supposed to mean.
--
-- So this is a precomputed aggregate over data the application deliberately
-- does not hold, written once at import from popularity.csv. It is
-- denormalised by necessity, not by optimisation: there is no table here it
-- could be derived from.

ALTER TABLE product
    ADD COLUMN purchase_count INT NOT NULL DEFAULT 0;

ALTER TABLE product
    ADD CONSTRAINT product_purchase_count_not_negative
        CHECK (purchase_count >= 0);

-- The POPULARITY candidate source reads this ordering directly. The id is part
-- of the index because it is the tie-break: products with equal purchase
-- counts must come back in a fixed order, or the engine's determinism tests
-- would depend on which rows PostgreSQL happened to return first.
CREATE INDEX product_popularity ON product (purchase_count DESC, id ASC);
