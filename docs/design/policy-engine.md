# Policy Engine — Design Specification

Status: design, pre-implementation. Authored before any code, per the
architectural-ownership requirement. Implementation must conform to this
document; where code and this document disagree, this document is the
specification and the code is wrong.

Package: `com.example.softwareproject.policy`

---

## 1. Purpose

Allow an administrator to change recommendation behaviour through stored,
validated configuration rather than by editing and recompiling source code.

Non-goals: a general-purpose rules engine, arbitrary user-supplied expressions,
machine-learned policies.

---

## 2. Three evaluation scopes

A single rule model, evaluated at three distinct points. Every policy declares
its `scope`. The scope determines what data its conditions may reference and
which actions are legal.

| Scope | Evaluated | Conditions may reference | Legal actions |
|---|---|---|---|
| `PRE_RETRIEVAL` | Once per request, before any candidate source is called | `user`, `context` | `ENABLE_SOURCE`, `DISABLE_SOURCE` |
| `CANDIDATE` | Once per candidate, after retrieval | `user`, `context`, `product`, `candidate` | `EXCLUDE`, `BOOST`, `PENALIZE` |
| `POST_RANKING` | Once over the ranked list | `user`, `context` | `CAP_PER_CATEGORY` |

This split exists because the three act on different things: a source decision
has no candidate to evaluate against, and a diversity cap cannot be decided one
candidate at a time. Collapsing them into one scope would make evaluation order
depend on data rather than on configuration, which breaks determinism.

Validation rejects a policy whose action is illegal for its scope, or whose
conditions reference a namespace unavailable in its scope.

---

## 3. Rule representation

Stored as `jsonb`. Validation happens in two stages, in Java, with a clean
division of responsibility:

| Stage | Class | Question it answers | Example rejection |
|---|---|---|---|
| Structural | `PolicyDefinitionCodec` | Is this the definition language at all? | nested group, unknown field name, unknown operator, unknown key, malformed JSON |
| Semantic | `PolicyValidator` | Is this a sensible, legal policy? | `EXISTS` carrying a value, negative `BOOST`, action illegal for scope, field outside the scope's namespaces |

Both run on write and again on load. Invalid policies are rejected on write
and, if found on load, are skipped with an error-level log entry — never
partially applied. `PolicyDefinitionCodec.read` reports every problem as a
`PolicyViolation` and never throws, because a policy that fails to parse must
be *skipped*, which is impossible if the failure arrives as an exception out of
a mapping layer.

An earlier draft of this section specified a JSON Schema document. That was
dropped during increment 3, for two reasons recorded here rather than silently:
a schema can constrain the shape of the JSON but cannot express the rules that
actually matter — operator/type compatibility against the field registry,
scope/namespace compatibility, scope/action compatibility — so the semantic
validator was needed regardless and the schema would have been a second,
partially redundant definition of the format to keep in step. And an unknown
field name must be refused against the *live* `ConditionField` registry, so
that adding a field is one code change; a schema would duplicate the list and
could drift from it. One owner per rule.

Each stage is deliberately narrow. The codec checks shape, not sense, so
`EXISTS` carrying a value parses cleanly and is then rejected by the validator
as `condition.value.forbidden`. Nesting is the mirror case: `ConditionGroup`
holds a flat `List<Condition>`, so a nested group cannot be represented in Java
at all and can only be refused while reading JSON.

```json
{
  "id": "no-repurchase",
  "name": "Exclude already purchased products",
  "scope": "CANDIDATE",
  "type": "HARD",
  "priority": 10,
  "enabled": true,
  "when": {
    "all": [
      { "field": "product.purchased_by_user", "op": "EQ", "value": true }
    ]
  },
  "then": { "action": "EXCLUDE" }
}
```

```json
{
  "id": "summer-dresses",
  "name": "Boost dresses in summer",
  "scope": "CANDIDATE",
  "type": "SOFT",
  "priority": 100,
  "enabled": true,
  "when": {
    "all": [
      { "field": "product.product_group", "op": "EQ", "value": "Dresses" },
      { "field": "context.season", "op": "EQ", "value": "SUMMER" }
    ]
  },
  "then": { "action": "BOOST", "value": 0.20 }
}
```

```json
{
  "id": "cold-start-sources",
  "name": "Skip BPR and visual for customers with no history",
  "scope": "PRE_RETRIEVAL",
  "type": "HARD",
  "priority": 10,
  "enabled": true,
  "when": {
    "all": [
      { "field": "user.interaction_count", "op": "EQ", "value": 0 }
    ]
  },
  "then": { "action": "DISABLE_SOURCE", "value": ["BPR", "VISUAL"] }
}
```

### 3.1 Condition structure

A condition group is exactly one of `all` or `any`, holding one or more leaf
conditions. **Nesting is not permitted** — a group contains leaves only.

This is a deliberate restriction. Arbitrary nesting makes rules hard to reason
about, hard to preview, and hard to test exhaustively. Anything requiring
nesting can be expressed as two policies.

A leaf condition is `{ "field": ..., "op": ..., "value": ... }`.

A group holds exactly one of `all` or `any` — never both, never neither — over
a flat list of leaf conditions. **An empty condition group matches nothing, not
everything.** Ordinary logic makes `ALL` over an empty set vacuously true, which
would make a rule with no conditions apply to every candidate; a rule with no
conditions is almost certainly an authoring mistake, and the safe reading of a
mistake is "has no effect" rather than "affects everything". Emptiness is a
semantic question, so the codec parses an empty group without complaint and
`PolicyValidator` reports it as `when.empty`.

### 3.2 Field registry (closed set)

Each field has a declared type, declared on the enum constant rather than
parsed out of the wire name. `PolicyValidator` checks operator/type
compatibility against it, so `product.available GT 5` is rejected at write
time. A field is written to JSON by its wire name, never by its Java constant
name, so renaming a constant cannot invalidate stored policies.

| Field | Type |
|---|---|
| `user.interaction_count` | NUMBER |
| `user.days_since_last_purchase` | NUMBER |
| `user.top_product_group` | STRING |
| `user.is_new` | BOOLEAN |
| `user.preferred_colour` | STRING |
| `user.preferred_product_group` | STRING |
| `user.shopping_for` | STRING |
| `user.age` | NUMBER |
| `context.season` | ENUM (SPRING, SUMMER, AUTUMN, WINTER) |
| `context.request_type` | ENUM (HOMEPAGE, SIMILAR_ITEM, WISHLIST) |
| `product.product_group` | STRING |
| `product.product_type` | STRING |
| `product.colour_group` | STRING |
| `product.department` | STRING |
| `product.index_group` | STRING |
| `product.available` | BOOLEAN |
| `product.purchased_by_user` | BOOLEAN |
| `product.in_wishlist` | BOOLEAN |
| `candidate.source` | ENUM (VISUAL, BPR, CATEGORY, POPULARITY) |
| `candidate.source_rank` | NUMBER |
| `candidate.source_score` | NUMBER |

Twenty-one fields: the eighteen of the original specification, and three
added in increment 9 (below). Adding one is a code change plus a registry
entry plus a test. It is not configuration. This is the boundary that keeps the engine
safe, and `ContextFieldTest` asserts the count so that the registry and this
table cannot drift apart again — defect 8 was exactly that, a registry with
fourteen entries against a specification that named sixteen, which no test
caught because no test used the missing two.

**Stated preferences, and why they are policy fields rather than ranking
input.** `user.preferred_colour` and `user.preferred_product_group` hold what
a customer said about themselves during onboarding, as distinct from the four
fields above them, which are all derived from what they did. They are STRING
rather than ENUM: the values come from the catalogue's own colour and product
group vocabulary, which the dataset defines and which no enum here should
duplicate.

**Shopping-for, age and index group (increment 9).** Scope added after the
plan, by the author, because the recommender could not be conditioned on who
the customer is. `user.shopping_for` is the customer's answer to "what are
you shopping for?" at registration: one of the dataset's five index groups,
Ladieswear, Menswear, Divided, Baby/Children and Sport, compared with
`product.index_group`, which comes from `articles.csv`. It is deliberately
not gender. The dataset has no gender, and the index groups are accurate to
the data without storing a protected characteristic. `user.age` is stated and
optional, 16 to 120: an attribute a policy can read, not a filter.

Neither is applied in the orchestrator. Conditioning a customer's
recommendations on what they shop for is a rule, and rules are policies: the
seeded `menswear-only` policy (HARD, CANDIDATE) excludes every product whose
index group is not Menswear when the customer shops for Menswear. Being a
policy, it is visible, can be switched off, and is recorded in the
attribution like any other. A customer who has not said is unaffected,
because a condition on a null field is false. Every imported customer is in
that position: they never stated one, and a value derived from purchases
would assert something nobody said.

The same null rule cuts the other way for products. A product with no index
group is not "not Menswear" to `NEQ`: the condition is false and the product
is kept. On a catalogue imported before V11 that is every product, so the
hard exclusion would fail open (defect 51). V12 therefore seeds a second
disabled policy, `menswear-only-unknown-group`, which uses `NOT_EXISTS` to
exclude a Menswear shopper's products of unknown index group. It is two
policies because groups cannot be nested; an administrator enables both.

A stated preference cannot feed the visual source — a colour is not an
embedding — so the alternative was to apply it directly in the ranking code.
That would put a recommendation decision outside the policy engine, which
section 1 of `CLAUDE.md` exists to prevent. As a policy field it is an
administrator's choice how much a stated colour preference is worth, changed
without a deployment, which is the configurability this project is about:

```json
{
  "when": { "all": [
    { "field": "product.colour_group", "op": "EQ", "value": "Black" },
    { "field": "user.preferred_colour", "op": "EQ", "value": "Black" }
  ]},
  "then": { "action": "BOOST", "value": 0.15 }
}
```

A null preference — a customer who skipped onboarding — makes the condition
false under the rule in section 3.5, so the policy has no effect on them
rather than matching everything.

### 3.3 Operators

| Operator | Valid for |
|---|---|
| `EQ`, `NEQ` | all types |
| `IN`, `NOT_IN` | STRING, ENUM, NUMBER (value is an array) |
| `GT`, `GTE`, `LT`, `LTE` | NUMBER |
| `EXISTS` | all types (value omitted) |
| `NOT_EXISTS` | all types (value omitted). Added in increment 9 (defect 51): the only condition that matches a missing value |

### 3.4 Actions

| Action | Type | Value |
|---|---|---|
| `EXCLUDE` | HARD | none |
| `BOOST` | SOFT | number, `0 < v <= 1.0` |
| `PENALIZE` | SOFT | number, `0 < v <= 1.0` (subtracted) |
| `ENABLE_SOURCE` / `DISABLE_SOURCE` | HARD | array of source names |
| `CAP_PER_CATEGORY` | HARD | integer `>= 1` |

`PENALIZE` takes a positive magnitude and subtracts it. A negative `BOOST` is
rejected by `PolicyValidator` — two ways to express one thing invites
inconsistency.

### 3.5 No code execution

No scripting engine, no expression language (no SpEL, JEXL, or Nashorn), no
reflective dispatch on rule content. Fields resolve through a registry of
typed accessors; operators are a sealed set; actions are an enum. A policy is
data interpreted by fixed code, never code.

---

## 4. Evaluation algorithm

### 4.1 Ordering (the basis of determinism)

Applicable policies are selected, then **sorted once** by:

1. `priority` ascending (lower number = evaluated earlier)
2. `id` ascending, as tie-break

Evaluation iterates that sorted `List`. It must never iterate a `HashSet` or
`HashMap`, and must never rely on the order a repository returned rows in.

### 4.2 Pre-retrieval phase

```
enabledSources := all sources, in declared order
for each PRE_RETRIEVAL policy p, in sorted order:
    if matches(p.when, user, context):
        apply p.then to enabledSources   # ENABLE or DISABLE
        record (p.id, p.then)
if enabledSources is empty:
    enabledSources := [POPULARITY]       # floor; never return nothing
    record floor applied
```

The floor matters: a misconfigured policy set must degrade to something, not to
an empty response.

### 4.3 Candidate phase

Hard pass, then soft pass. The order is the mechanism that guarantees hard
precedence — a candidate removed in the hard pass is not present in the soft
pass, so no adjustment can resurrect it.

```
survivors := []
for each candidate c:
    excludedBy := null
    for each CANDIDATE policy p where p.type = HARD, in sorted order:
        if matches(p.when, user, context, c.product, c):
            excludedBy := p.id
            if not dryRun: break        # short-circuit in normal operation
    if excludedBy is null:
        survivors.append(c)
    else:
        record (c.productId, excludedBy, EXCLUDED)

for each candidate c in survivors:
    adjustment := 0.0
    for each CANDIDATE policy p where p.type = SOFT, in sorted order:
        if matches(p.when, user, context, c.product, c):
            adjustment := adjustment + signedValue(p.then)
            record (c.productId, p.id, signedValue(p.then))
    adjustment := clamp(adjustment, -ADJUSTMENT_CAP, +ADJUSTMENT_CAP)
    c.finalScore := c.baseScore + adjustment
```

Two subtleties that are easy to get wrong:

- **The cap applies to the total**, not per policy. Ten boosts of 0.2 each
  clamp to the cap, they do not sum to 2.0.
- **Floating-point addition is not associative.** Summing in a different order
  can produce a different last bit. The fixed `(priority, id)` order is
  therefore part of the specification, not an implementation detail. The
  determinism test must assert bit-identical scores across shuffled policy
  input order.

In `dryRun` mode the hard pass does not short-circuit, so the preview can show
every policy that would have excluded a product, not just the first.

### 4.4 Ranking

```
sort survivors by finalScore descending,
                then productId ascending      # mandatory tie-break
```

Without the `productId` tie-break, equal scores order arbitrarily and the
determinism test fails intermittently. Equal scores are common once adjustments
clamp.

### 4.5 Post-ranking phase

```
cap := value from the single enabled CAP_PER_CATEGORY policy, else unlimited
result := []
counts := empty map
for each candidate c in ranked order:
    if counts[c.product.product_group] < cap:
        result.append(c)
        counts[c.product.product_group] += 1
    if result.size = N: break
# if result is shorter than N, fill from the skipped candidates in ranked order
```

Skipped candidates are appended rather than dropped, so a strict cap cannot
return fewer than N recommendations when N are available.

If more than one `CAP_PER_CATEGORY` policy is enabled, the one first in sorted
order wins and the others are recorded as overridden. Validation warns on
configuration save.

---

## 5. Conflict resolution rules

Stated explicitly, because these are what the tests assert and what the report
must document.

| # | Situation | Resolution |
|---|---|---|
| 1 | HARD and SOFT both match a candidate | HARD wins absolutely; the candidate is excluded and never scored |
| 2 | Two HARD policies match | Candidate excluded. Attribution is the first in `(priority, id)` order; `dryRun` reports all |
| 3 | Two SOFT policies match | Both apply, summed in `(priority, id)` order |
| 4 | Contradictory SOFT policies (+0.2 and −0.2) | Net zero. Not an error — the model is additive by design |
| 5 | Total adjustment exceeds the cap | Clamped to ±`ADJUSTMENT_CAP` |
| 6 | Equal `priority` | Broken by `id` ascending |
| 7 | Policy disabled | Never evaluated; cannot appear in attribution |
| 8 | All sources disabled by policy | Floor to `POPULARITY` |
| 9 | All candidates excluded | Empty recommendation list with a reason code — not an error, and not a silent fallback |
| 10 | Condition references a null product attribute | Condition evaluates false (`EXISTS` too), except `NOT_EXISTS`, which is true. Never throws |

Rule 10 deserves emphasis: a null attribute must not throw and must not make a
policy match. H&M product metadata has nulls, so this path will be exercised.

---

## 6. Attribution

Every recommendation records which policies affected it. This is required for
explainability and is also what makes the engine debuggable.

```
policy_application(
  recommendation_id  uuid,
  product_id         text,
  policy_id          text,
  effect             enum(EXCLUDED, BOOSTED, PENALIZED, SOURCE_DISABLED,
                          SOURCE_ENABLED, CAPPED),
  value              numeric null
)
```

No policy may affect output without writing a row here. A silent policy effect
is a defect.

---

## 7. Dry-run preview

Takes a policy set — which may include unsaved policies — plus a sample of
users and products, and returns what would happen. It must not write any
`policy_application` rows, must not touch stored profiles, and must not emit
cache entries. Implementation: the same evaluation code with a no-op
attribution sink and `dryRun = true`.

A separate preview implementation would drift from the real one and make the
preview worthless. The specification requires the same code path.

---

## 8. Persistence

```sql
CREATE TABLE policy (
  id          TEXT PRIMARY KEY,
  name        TEXT        NOT NULL,
  scope       TEXT        NOT NULL,
  type        TEXT        NOT NULL,
  priority    INT         NOT NULL,
  enabled     BOOLEAN     NOT NULL DEFAULT false,
  definition  JSONB       NOT NULL,
  version     INT         NOT NULL DEFAULT 0,
  created_at  TIMESTAMPTZ NOT NULL,
  updated_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX policy_scope_enabled_idx ON policy (scope, enabled, priority, id);
```

New policies default to `enabled = false`. An administrator previews, then
enables. `version` supports optimistic locking so two concurrent edits cannot
silently overwrite each other.

---

## 9. Required tests

Written before implementation. Each row is at least one test.

| Area | Case | Expected |
|---|---|---|
| Precedence | HARD exclude + SOFT boost 1.0 on same candidate | Excluded |
| Precedence | SOFT boost evaluated at lower priority than HARD exclude | Excluded |
| Priority | Two SOFT policies, order swapped in input | Identical final score, bit-for-bit |
| Priority | Equal priority, ids `b` and `a` | `a` applied first |
| Cap | Six BOOST 0.2 policies match, cap 0.5 | Adjustment exactly 0.5 |
| Cap | BOOST 0.4 and PENALIZE 0.9, cap 0.5 | Adjustment −0.5 |
| Contradiction | BOOST 0.2 and PENALIZE 0.2 | Adjustment 0.0, both attributed |
| Enabled | Disabled policy that would exclude | Candidate survives, no attribution row |
| Nulls | Condition on a null `colour_group` | False, no exception |
| Nulls | `EXISTS` on a null attribute | False |
| Nulls | `NOT_EXISTS` on a null attribute | True: the product is excluded |
| Determinism | Same inputs, 100 runs | Identical ordered output |
| Determinism | Policies supplied in shuffled order, 100 permutations | Identical ordered output |
| Tie-break | Two candidates, equal final score | Ordered by `productId` ascending |
| Sources | Policy disables every source | Floors to POPULARITY, floor attributed |
| Sources | DISABLE then ENABLE at lower priority on same source | Last in sorted order wins |
| Exhaustion | Hard policies exclude every candidate | Empty list, reason code, no exception |
| Diversity | Cap 2, eight candidates all one group | Two from that group, then fill from skipped |
| Diversity | Two CAP policies enabled | First in sorted order applies, other attributed as overridden |
| Dry-run | Preview an unsaved policy | Correct result, zero `policy_application` rows written |
| Dry-run | Preview with two matching HARD policies | Both reported, no short-circuit |
| Codec | Nested condition group | Rejected on write |
| Codec | Unknown field name | Rejected on write |
| Codec | Unknown operator | Rejected on write |
| Codec | Unknown action | Rejected on write |
| Codec | Group holding both `all` and `any`, or neither | Rejected on write |
| Codec | Unknown JSON key (e.g. `operator` for `op`) | Rejected, not ignored |
| Codec | Malformed JSON, empty input, null input | Reported as a violation, never thrown |
| Codec | Definition written then read | Equal to the original |
| Codec | Field serialised by wire name | Java constant name absent from the JSON |
| Codec | The worked example in section 3, parsed as written | Accepted |
| Validator | `product.available GT 5` | Rejected on write |
| Validator | Negative BOOST value | Rejected on write |
| Validator | `EXISTS` or `NOT_EXISTS` carrying a value | Rejected on write |
| Validator | Empty condition group | Rejected on write as `when.empty` |
| Validator | `CANDIDATE` scope with `DISABLE_SOURCE` action | Rejected on write |
| Validator | `PRE_RETRIEVAL` scope referencing `product.*` | Rejected on write |
| Concurrency | Two edits to one policy with the same `version` | Second rejected |

---

## 10. Open values

| Value | Needs |
|---|---|
| `ADJUSTMENT_CAP` | A decision once base score distributions are observed. Start at 0.5 and record the basis |
| Default `CAP_PER_CATEGORY` | A decision once catalogue group distribution is observed |

Both are configuration, not constants in code.
