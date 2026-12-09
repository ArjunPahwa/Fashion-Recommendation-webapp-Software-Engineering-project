-- Preferences a customer states about themselves, as distinct from what the
-- system infers from their behaviour.
--
-- Both nullable, and null is meaningful: it means the customer skipped
-- onboarding or declined to answer. The policy engine evaluates a condition on
-- a null field as false, so a policy that boosts a stated colour has no effect
-- on someone who stated none, rather than matching everyone. An empty string
-- would be a value and would match, which is why nothing writes one.
--
-- TEXT rather than an enumerated type: the values come from the catalogue's
-- own colour and product group vocabulary, which the dataset defines. A
-- database enum here would duplicate that list and then drift from it.

ALTER TABLE customer
    ADD COLUMN preferred_colour TEXT;

ALTER TABLE customer
    ADD COLUMN preferred_product_group TEXT;

ALTER TABLE customer
    ADD CONSTRAINT customer_preferred_colour_not_blank
        CHECK (preferred_colour IS NULL OR length(trim(preferred_colour)) > 0);

ALTER TABLE customer
    ADD CONSTRAINT customer_preferred_product_group_not_blank
        CHECK (preferred_product_group IS NULL OR length(trim(preferred_product_group)) > 0);
