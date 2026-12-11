-- Increment 9, scope added after the plan by the author: the recommender
-- could not be conditioned on who the customer is.
--
-- product.index_group is the dataset's own answer to "who is this for?":
-- articles.csv index_group_name, one of Ladieswear, Menswear, Divided,
-- Baby/Children and Sport. TEXT without a list, like the other catalogue
-- attributes (V3): the dataset defines the vocabulary.
--
-- customer.shopping_for is the customer's answer to "what are you shopping
-- for?", asked at registration. Deliberately not gender: the dataset has no
-- gender, and these five groups are accurate to the data without storing a
-- protected characteristic. Here the list is closed, because it is the set
-- of choices the form offers. Null means the customer has not said, which
-- is the case for every imported customer: they never stated one, and a
-- value derived from their purchases would assert something nobody said.
--
-- customer.age is an attribute policies can read, not a filter. Optional;
-- 16 to 120, the lower bound being the dataset's membership floor.

ALTER TABLE product
    ADD COLUMN index_group TEXT;

ALTER TABLE product
    ADD CONSTRAINT product_index_group_not_blank
        CHECK (index_group IS NULL OR length(trim(index_group)) > 0);

ALTER TABLE customer
    ADD COLUMN shopping_for TEXT;

ALTER TABLE customer
    ADD CONSTRAINT customer_shopping_for_valid
        CHECK (shopping_for IN ('Ladieswear', 'Menswear', 'Divided', 'Baby/Children', 'Sport'));

ALTER TABLE customer
    ADD COLUMN age INTEGER;

ALTER TABLE customer
    ADD CONSTRAINT customer_age_valid
        CHECK (age BETWEEN 16 AND 120);
