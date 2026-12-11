# Increment 9 — conditioning recommendations on who the customer is

> **DRAFT.** Written by the assistant from the commit history and the session
> record, for the author to correct. Sections marked *author* are the
> author's to write.

**Dates:** 2026-12-11

**Scope added after the plan.** This work is not in
`docs/process/delivery-plan.md`, and unlike increments 6 to 8 it is not a gap
against the proposal either: it is new scope, added deliberately. The author's
reason: **the recommender could not be conditioned on who the customer is.**

What it adds: a customer says what they are shopping for, and optionally their
age, at registration. Both are attributes the policy engine can read. A seeded,
disabled policy demonstrates the rule "a Menswear shopper sees only Menswear".

Not gender. The dataset has none, and its `index_group_name` (Ladieswear,
Menswear, Divided, Baby/Children, Sport) is accurate to it without storing a
protected characteristic. The filtering is not hard-coded in the orchestrator:
it is a policy, visible, switchable and recorded in the attribution like any
other (CLAUDE.md §1, §3).

## Steps

Each step went in as two commits, the failing tests first.

| Step | Failing tests | Implementation |
|---|---|---|
| 1. Fixtures carry the index group, selection unchanged | `f325c98` | `c024519` |
| 2. Columns `product.index_group`, `customer.shopping_for`, `customer.age` (V11), filled on import | `8a070f7` | `0ce9078` |
| 3. Policy fields `user.shopping_for`, `user.age`, `product.index_group` | `dd44744` | `1524dff` |
| 4. Registration and preferences collect both; onboarding by shopping-for | `8ed8335` | `df47839` |
| 5. Seeded policy `menswear-only`, disabled (V12) | `0944a98` | `5a3c527` |
| 6. Catalogue filter by index group | `fdb3880` | `e220538` |
| Defects 51 and 52, after the review | `bb5ce0f` | `3c9cb09` |

Step 1 regenerated `data/artifacts/products.jsonl` with
`build_fixtures.py --catalogue-only`. Checked after the run: 4,982 products,
the same ids in the same order, every other field unchanged, and
`product_vectors.bin` byte-identical (`cmp`).

## Also in this pull request

- **The increment 8 restyle and dark mode** (`74de209`, `50680c4`, `8113ee5`).
  They were pushed to `increment/08-frontend-coverage` after PR #9 had
  merged, so they never reached `main`. Merged in here at the author's
  request (`43fad13`).
- **Dark is the default theme**, by the author's decision, replacing
  "follow the system". System, Light and Dark remain choices in the header.
  Failing tests `f0e96f9`, then `7487410`.

- **Recommendations update after an action**, by the author's decision.
  After a like or a wishlist change on the Recommendations tab, the list is
  fetched again and swapped in (failing tests `0f2b3e6`, then `fb653d8`). The author
  chose this over a "your recommendations changed" prompt and over server
  push, and chose to put it in this pull request rather than a later one.
  Assistant decisions, for confirmation:
  - the current list stays visible until the new one arrives;
  - a failed update keeps it, with a status line;
  - only the newest request may land, so quick clicks cannot leave an older
    list showing;
  - opening a product (a VIEW) does not refresh, because it leaves the tab.

## The author's decisions

- **Imported customers' `shopping_for` is left null.** The dataset does not
  say what they shop for, and inferring it from purchase history would be the
  assistant inventing an answer the customer never gave. A condition on null
  is false, so every seeded or authored shopping-for policy leaves imported
  customers alone.
- **Onboarding samples from the customer's own index group.** The problem it
  solves: POPULARITY's pool of 50 (`POOL_PER_SOURCE`) holds no Menswear at
  all. The first Menswear product is at popularity rank 57, the first
  Baby/Children product at rank 1,216. A Menswear shopper shown the usual
  onboarding sample would like Ladieswear, VISUAL would then find Ladieswear,
  and with the policy enabled every candidate would be excluded. Choosing what
  a new customer is first shown is not filtering: the policy remains the only
  thing that removes products from recommendations.
- **Shopping-for is required at registration; age is optional, 16 to 120.**
  Shopping-for is the point of the feature. Age is something a policy may read
  and nothing needs. 16 is the dataset's membership floor.
- **"Make it filterable"**: the policy's effect is seen in Recommendations, and
  the Catalogue gets a plain index-group filter as well.

## Decisions the assistant made without asking

For the author to confirm or reverse.

1. **The reading of "make it filterable".** Taken as a query parameter
   `indexGroup` on `/api/products` and a "Shopping for" select on the
   Catalogue tab, defaulting to everything. It is a filter the customer
   chooses, not policy evaluation: the catalogue does not run the engine.
   Flagged at the time as an assumption, not confirmed.
2. **A `--catalogue-only` flag on `build_fixtures.py`, and a guard.** Adding a
   column should not need the 31-million-row transaction stream re-read or the
   dates re-based. The guard fails the build if the set of product ids would
   differ from the previous `products.jsonl`, which turns "the selection must
   not change" from a check done once into one done on every run.
3. **The script tests use `unittest` and do not run in CI.** They need pandas
   and numpy. Adding those to CI is a dependency, which needs the author's
   agreement (§9). Run locally with the research venv.
4. **The importer reads `age` by column name**, not position, and a missing
   column is an error rather than every age null.
5. **A product with no index group is kept, even for a Menswear shopper.**
   `NEQ` on a null field is false, by the engine's existing rule that a
   condition on null is false, so "unknown" is not treated as "not
   Menswear". Stated in a test (`ContextFieldTest`) rather than changed: an
   exception for one field would be a second rule.
6. **Shopping-for can be changed in Preferences but not removed.** A PUT
   replaces every field, and shopping-for is required at registration, so it is
   required on the PUT too.
7. **Onboarding falls back to the whole catalogue** when the shopper's group
   has nothing to show, as with a catalogue imported before V11, whose
   products have no index group. An empty onboarding screen helps nobody.
8. **The seeded policies**: `menswear-only` and, after defect 51,
   `menswear-only-unknown-group`. Both `CANDIDATE` scope, `HARD`, priority 10,
   disabled. Disabled by the rule CLAUDE.md §3a gives for seeded
   jobs (anything that removes or replaces data waits for a person), applied
   to policies. `ON CONFLICT DO NOTHING` leaves an administrator's own policy
   of that id alone.
9. **`ShoppingFor` holds the five values once** for both request records. The
   database CHECK in V11 is the second copy, and the frontend's
   `SHOPPING_FOR` the third; nothing ties the three together except tests at
   each layer.
10. **The Preferences screen now shows the backend's message** when a save is
    refused (for example an age of 12), as the other screens do since the
    increment 8 theme. It used to show fixed text.

## Verification

- Java suite: 482 tests, all passing (447 at the close of increment 8; 476 before the defect 51 and 52 fixes).
- Frontend suite: 93 tests (75 in `main` at the close of increment 8; 6 more came with dark mode).
- Script tests: 6, `PYTHONDONTWRITEBYTECODE=1 ~/Desktop/Course/HnM/.venv/bin/python
  -m unittest scripts/test_build_fixtures.py`. Not in CI (decision 3).
- `RecommendationApiTest.seededMenswearPolicy` applies V12's own SQL, as
  `JobAdminApiTest` does for V10, checks the policy arrives disabled and
  usable, enables it over HTTP, and watches a Menswear shopper's list lose the
  one Ladieswear product while an administrator's list is unchanged.
- Not clicked through in the browser. *Author.*

## Defects

- **Defect 50**, pre-existing and not fixed: `theLimitIsRespectedAndCapped`
  returned no products three runs in a row on a loaded machine, because every
  source overran its 140 ms limit on a cold first request.

## Review at the close

The reviewer agent ran on `git diff main...HEAD` (12 commits, 52 files).
Confirmed clean:
- V1–V10 are untouched.
- The catalogue filter is a browse filter, not recommendation filtering.
- The three new fields come from the closed registry.
- Every story has its failing-test commit first.
- The request records validate.
- Onboarding takes the customer id from the token.
- The V11 CHECKs pass for null.
- `Baby/Children` is encoded correctly in a query parameter.

Findings, logged as defects 51 to 54. Each fix is a design choice. The
author chose to fix 51 and 52 on this branch (see below), and 53 and 54
stay open:

- **51 (medium)**: `menswear-only` fails open for a product with no index group.
  A catalogue imported before V11 has none, so enabling the policy excludes
  nothing, and the attribution says nothing fired. This is §3's "hard always
  wins" meeting the engine's "a condition on null is false" (decision 5).
- **52 (medium)**: a customer re-import overwrites the age that the demo
  account stated in Preferences. Defect 32 settled that what a customer does in
  the application survives a re-import.
- **53 (low)**: an age that is not a number reaches the backend as null, and
  since a PUT replaces every field, the stored age is erased with "Saved.".
  Suspected, not checked: `25.5` may be coerced to 25 rather than refused.
- **54 (low, suspected)**: one malformed or out-of-range age in the fixtures
  aborts the whole customer import, with an error that does not name the row.
  The current data (17 to 76) does not trigger it.

**The author's fixes, after the review.** Failing tests first (`bb5ce0f`),
then the fix (`3c9cb09`):
- **51**: the author chose a `NOT_EXISTS` operator and a second seeded policy,
  over two alternatives. Making `NEQ` true on a missing value would change the
  meaning of every existing policy. Documenting the limitation would leave the
  hard exclusion failing open. V12 was edited rather than adding V13, because
  it has not been merged. The two rules are separate policies because groups
  cannot be nested.
- **52**: the author chose to set age only when the import creates the
  customer, over exempting the demo account alone, or recording who set each
  age. The dataset's age is a starting value; the customer owns it after.

Process notes from the review:
- The failing frontend test in `fdb3880` failed partly for the wrong reason:
  it looked at the image fetch rather than the listing fetch. It was corrected
  in `e220538`, which says so.
- The V12 test applies a copy of the migration's SQL, not what Flyway applied.
- Onboarding narrows to the shopper's group even while the policy is disabled.
- An imported customer must now choose a shopping-for before Preferences will
  save.

## Still open

- Browser click-through of registration, Preferences, the Catalogue filter, and
  enabling the two Menswear policies. *Author.*
- Defects 53 and 54, open.
- §3a as a recorded deviation from the proposal, queued 2026-12-10.

## What I would do differently

*Author.*
