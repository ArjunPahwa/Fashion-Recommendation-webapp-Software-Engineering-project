# Increment 8 — the frontend catches up with the backend

> **DRAFT.** Written by the assistant from the commit history and the session
> record, for the author to correct. Sections marked *author* are the
> author's to write.

**Dates:** 2026-12-11

Theme: the frontend covered about half the backend. The author set three
phases, each to stop and be reported before the next:
1. Category 1 completeness;
2. making the recommender visible;
3. administrator depth.

Views stay switched by state, styling stays in the one hand-written
stylesheet, and there is no router and no component library.

**Departure from the delivery plan.** Like increments 6 and 7, this work is
outside `docs/process/delivery-plan.md`. The author's reason is that these are
gaps against the approved proposal, not new scope:
- §3 names interaction history, wishlists and preferences as Category 1
  deliverables;
- §10 puts catalogue and interactions in core scope;
- §7 names interactions among what is verified.

## Phase 1 — Category 1 completeness

**Scope.** It covers:
- a registration form;
- like and wishlist controls on a product card shared by every view;
- a Wishlist view;
- a Preferences view.

It leaves out everything in phases 2 and 3. The backend is unchanged: the API
already had every endpoint.

### The author's decisions

- **Like is drawn as done, never as a toggle,** and no endpoint is added. The
  API has no DELETE for a like.
- **Wishlist toggles** with POST `WISHLIST` and DELETE
  `/api/me/wishlist/{id}`.
- **VIEW and PURCHASE are a stated limitation**, in the README and here. There
  is no product page and no checkout, and none is invented. Phase 2's product
  detail view will give VIEW an honest place to be recorded.
- **Acceptance:** sign in, like several lower-body garments, reload
  Recommendations, and the degradation banner changes from naming VISUAL and
  BPR to naming BPR alone.

### Decisions the assistant made without asking

Listed for the author to confirm or overturn.

- **Registration signs in straight afterwards,** with the same credentials,
  rather than returning to the sign-in form.
- **Registration names a duplicate email.** The API already answers 409
  `duplicate_email`, so naming it reveals nothing the API does not. Sign-in
  still does not say which credential was wrong.
- **Likes are known only for the session.** No endpoint reads likes back.
  After a reload the button offers "Like" again, and a second like records a
  second `LIKE`, which counts twice in the profile. A GET for likes would fix
  this, and it is a backend change the author did not ask for.
- **The wishlist is fetched once, after sign-in,** and held in `App`. The
  calls that change it keep it current, and every view reads the same list,
  the Wishlist view included, so no card can disagree with another. If that
  fetch fails, the wishlist buttons are disabled rather than guessing.
- **Preferences are two free-text fields.** No endpoint lists the valid
  colours or product groups. A blank answer is sent as `null`, as
  `PreferencesRequest` requires, because the policy engine treats an empty
  string as a value a rule could match.
- **The catalogue card keeps its purchase count** through an optional line on
  the shared card. "Do not redesign what exists."
- **The existing view tests** now pass the `activity` object that `App` gives
  every view. The card has no default for it, so a view left unwired fails
  instead of silently drawing no controls.

### Verification

Failing tests first: `2622f57` (14 failing; the existing 20 passed), then
`b1f3bfa`.
- **Frontend:** 34 tests, 0 failures. The production build compiles.
- **Java:** 444 tests, 0 failures, unchanged.

**Acceptance, in the real application,** with a fresh account registered
through the new form:

| Step | Result |
|---|---|
| New account, Recommendations | "Showing a reduced set: VISUAL and BPR returned nothing (SOURCE_EMPTY)" |
| Like five lower-body garments (three colours of Jade HW Skinny Denim TRS, Curvy Jeggings HW Ankle, SUPREME RW tights) | Each button became "Liked" and disabled |
| Reload Recommendations | "Showing a reduced set: BPR returned nothing (SOURCE_EMPTY)". Seven of the top ten are lower-body garments; before the likes the top ten held five, in popularity order |
| Add to wishlist, reload, open Wishlist | The product is there, read back from `GET /api/me/wishlist` |
| Preferences: leave colour blank, product group "Garment Lower body", save, reload | Saved and shown again. In the database the colour is `NULL`, not an empty string |

Every interaction row the UI wrote has `source = 'LIVE'`.

**Observed, not changed.** Products the customer has already liked can still
be recommended to them: Curvy Jeggings HW Ankle was third after the reload.
Whether to exclude interacted products is a ranking decision, and it is not
part of this phase.

**Environment note.** The acceptance run first failed to start. A host
PostgreSQL 16 service, started at boot, held port 5432, so the project
container could not bind it. The author stopped the service.

## Phase 2 — making the recommender visible

**Scope.** It covers:
- onboarding after registration;
- a product detail page that records views.

It leaves out explanations on the recommendation cards, by the author's
decision ("disable the explanations for now"). The backend is unchanged.

### The author's decisions

- **Onboarding is shown once, straight after registration,** and each pick
  records a `LIKE`, the same interaction the cards make. It can be skipped.
  An ordinary sign-in never shows it.
- **A `VIEW` is recorded every time a product's page is opened.** That is what
  a view is, and imported histories count every view too.
- **Explanations are disabled in the frontend for now.** The model runs on the
  CPU on this machine: `ollama ps` reports no GPU memory, and 20 explanations
  for one recommendation were still `PENDING` after 180 s. The backend still
  starts generation whenever recommendations are requested. Turning that off
  as well would be a separate change, and the author has not asked for it.

### Decisions the assistant made without asking

- **The `VIEW` is recorded at the click, not when the page mounts.**
  `main.jsx` renders under `React.StrictMode`, which runs effects twice in
  development, so an effect would have recorded two views per open. The real
  application recorded exactly two `VIEW` rows for two opens.
- **A `VIEW` that fails to record does not stop the page opening.** The
  product is still worth showing. This is the one interaction whose failure
  the UI does not report.
- **Onboarding has no product pages,** so a pick cannot turn into a detour, and
  no wishlist button. It uses the same card and the same Like button as
  everywhere else.
- **Onboarding's button reads "Skip" until something is picked,** then
  "Continue to recommendations".
- **The picture is the link to the product page.** The card's title stays a
  heading, and the button is labelled "Details of" plus the product name for
  screen readers.
- **The detail page shows the fields `GET /api/products/{id}` returns.**
  These are type, group, colour, department, purchases and availability.
  There is no description, because the response has none.
- **The like and wishlist buttons moved into one component,**
  `Interactions.jsx`, shared by the card and the detail page.

### Verification

Failing tests first: `eb0a016` (8 failing; "not shown on an ordinary
sign-in" passed already, as it should), then `af754b3`.
- **Frontend:** 43 tests, 0 failures. The production build compiles.
- **Java:** 444 tests, 0 failures, unchanged.

**In the real application,** with a fresh account registered through the form:

| Step | Result |
|---|---|
| Register | Onboarding shown, with 11 products (one per group) and no tabs |
| Pick Aguilera maxidress and Strap top | Both "Liked"; the button becomes "Continue to recommendations" |
| Continue | First visit to Recommendations: "BPR returned nothing". VISUAL already contributes, so the account left cold start on its first visit |
| Open Coral jumpsuit, back, open again | Page shows type, group, colour, department, purchases and availability. The database holds 2 `LIKE` and 2 `VIEW` rows for this account, all `LIVE` |

**Observed, not changed.** All 11 onboarding products are black. The
sampler spreads across product groups, but not across colours, so every new
profile starts with a pull towards black. The sampler is backend code and
outside this phase.

## Still open

- Phase 3.
- Explanations in the frontend, disabled for now by the author.
- §3a as a recorded deviation from the proposal: proposal line 157 says
  "incremental". Queued by the author on 2026-12-10.

## What I would do differently

*Author.*
