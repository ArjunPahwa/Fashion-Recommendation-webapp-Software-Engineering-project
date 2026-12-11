-- Increment 9, step 5: one policy demonstrating the shopping-for rule,
-- seeded disabled so that an administrator can enable it in the Policies
-- screen and watch a Menswear shopper's recommendations change.
--
-- The rule is a policy and not orchestrator code, by the author's decision:
-- conditioning recommendations on who the customer is is exactly what the
-- engine exists for, and a policy is visible, switchable and recorded in the
-- attribution like any other.
--
-- HARD and CANDIDATE: when the customer shops for Menswear, exclude every
-- candidate whose index group is not Menswear. A customer who has not said
-- what they shop for is unaffected, because a condition on a null field is
-- false. That includes every imported customer.
--
-- Disabled, because it removes products: the rule for seeded jobs (CLAUDE.md
-- section 3a) applied to policies. An administrator turns it on.
--
-- A condition on a missing value is false, so menswear-only's NEQ keeps a
-- product with no index group. On a catalogue imported before V11 that is
-- every product, and the hard exclusion would fail open (defect 51). The
-- second policy closes that with NOT_EXISTS. Two policies rather than one,
-- because condition groups cannot be nested: "NEQ Menswear or missing" is
-- two rules. An administrator enables them together.
--
-- ON CONFLICT DO NOTHING leaves alone a policy an administrator already
-- created with either id.
INSERT INTO policy (id, name, scope, type, priority, enabled, definition)
VALUES (
    'menswear-only',
    'Menswear shoppers see only Menswear',
    'CANDIDATE',
    'HARD',
    10,
    false,
    '{"when":{"all":[{"field":"user.shopping_for","op":"EQ","value":"Menswear"},{"field":"product.index_group","op":"NEQ","value":"Menswear"}]},"then":{"action":"EXCLUDE"}}'::jsonb
)
ON CONFLICT (id) DO NOTHING;

INSERT INTO policy (id, name, scope, type, priority, enabled, definition)
VALUES (
    'menswear-only-unknown-group',
    'Menswear shoppers do not see products of unknown index group',
    'CANDIDATE',
    'HARD',
    10,
    false,
    '{"when":{"all":[{"field":"user.shopping_for","op":"EQ","value":"Menswear"},{"field":"product.index_group","op":"NOT_EXISTS"}]},"then":{"action":"EXCLUDE"}}'::jsonb
)
ON CONFLICT (id) DO NOTHING;
