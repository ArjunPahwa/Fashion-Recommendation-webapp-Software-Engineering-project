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

## Phase 3 — administrator depth

Scope, from the author: jobs (list, enable and disable, edit the schedule,
run now, run history with status and timings), policy create and edit, and
the catalogue and customer imports from the admin screens. Tables and
buttons, nothing more. Left out: anything §10 does not ask for, such as
editing a job's retry settings or dependencies, which stay as seeded.

### The author's decisions

- **GET /api/admin/policies/{id} returns the definition.** No endpoint
  returned a policy's `when`/`then`, but PUT needs the whole definition, so
  an edit screen had nothing to start from. Options were: add the definition
  to the single-policy GET (a backend change), edit without prefill (retype
  the rule every time), or create only. The author chose the backend change.
  The list still carries no definitions.
- **The definition is entered as JSON in a text area.** The alternative, a
  structured form with drop-downs, would copy the closed schema into React,
  a second place that can disagree with the validator. With the text area
  the backend validator is the only judge, and its violations are shown as
  they come back.

### Decisions the assistant made without asking

For the author to confirm or overturn:

1. **The definition is returned as stored, not parsed by the codec.**
   `PolicyDetailResponse` reads the stored JSON into a plain tree, so a
   policy that no longer validates is still returned in full. That is the
   policy an administrator most needs to read. Field order follows the
   database's `jsonb`, not the codec's canonical order.
2. **The screen checks only that the text is JSON.** Anything that parses is
   sent, and the validator decides. Text that does not parse is refused
   without a request.
3. **A new policy is created disabled by default**, with scope `CANDIDATE`,
   type `SOFT` and priority 100 prefilled. Enabling is a separate,
   deliberate act, as on the list.
4. **Jobs, imports and history share one tab, "Jobs".** The import buttons
   sit above the jobs table rather than on a tab of their own.
5. **A job change sends the whole definition back as it was read**, with only
   the changed field replaced and the version it was read at. A 409 is not
   retried with the fresh version, for the reason the policy toggle already
   gives: the change was decided against a definition that no longer exists.
6. **A blank schedule is sent as `null`**, meaning "no schedule", which is
   how the two import jobs are seeded.
7. **Duration is `finishedAt − startedAt`**, shown in milliseconds; a run
   that has not started or finished shows a dash. Queued time is shown
   separately.
8. **Both import buttons are disabled while either import runs**, but only
   while the Jobs tab stays open: the flag is component state, so leaving
   the tab and returning re-enables them. The backend's 409 (defect 36) is
   what actually prevents a second import, and the screen says so if it
   happens.

### Verification

Failing tests first: `703adc9` (2 failing Java tests; "the list still
carries no definitions" passed already, as it should), then `b02dd75`;
`cc72fa8` (18 failing frontend tests), then `9242244`.
- **Frontend:** 61 tests, 0 failures, at the end of phase 3 (75 after defects 43 to 48). The production build compiles.
- **Java:** 447 tests, 0 failures.

**Against the running backend,** through the API the screens call (not
through the screens themselves; see below):

| Step | Result |
|---|---|
| List jobs | 3 jobs; the two imports disabled with no schedule, reconciliation enabled at `0 0 3 * * *` |
| PUT reconciliation with the schedule "every night" | 400 `job_definition_rejected`, `cronExpression: not a valid cron expression: every night`: the shape the screen shows |
| Run the disabled `CATALOGUE_IMPORT` | 409, a `SKIPPED` run with reason `DISABLED` |
| Run reconciliation before the catalogue was reloaded | 202 `PENDING`; attempt 1 failed with "No catalogue has been imported yet", attempt 2 succeeded after the import, 2,009 customers, 17.5 s |
| Import the catalogue | 4,982 products read and written, 4,982 vectors loaded |
| GET one policy | 200 with its definition |
| Create a policy naming `product.margin` | 400 `policy_rejected`, `when.all[0].field: unknown field product.margin; the field registry is closed` |

**Not verified in the browser.** Signing the browser in as the
administrator would have meant handling the administrator's credentials or
token, which the assistant does not do. The screens are covered by the
component tests and their requests by the run above; the author's own
click-through as administrator is still to do.

**Observed, not changed.** The reconciliation run retried after the
restart because the catalogue vectors live only in memory (defect 42's
area): its first attempt failed until the catalogue was re-imported. The
retry did what the scheduler specifies.

## Review at the close

The reviewer agent ran on `git diff origin/main...HEAD` (33 files; local
`main` was stale and was fast-forwarded before measuring). It found nothing
serious: no §1, §2b or §3 breach, every error shape the frontend handles
matches the backend, each phase has its failing-test commit before its
implementation, and both suites passed for it (Java 447, frontend 61).

**Logged as defects 43 to 49.** The author then decided to fix all seven
before merging; see "One theme" below.
blank priority sent as 0 (43, medium); registration reporting failure after
the account was created (44); an unsaved schedule lost on toggle (45); no
busy state, so a double click reads as someone else's conflict, and no
reload after a 409 (46); the server's messages replaced with fixed text
(47); `interactionsSkipped` left out of the import summary (48); the
frontend suite not run in CI, pre-existing (49, medium).

**Fixed at once, being documentation only:** a stale comment in `api.js`
saying VIEW had no product page; two stacked javadoc comments on
`StoredPolicy`; assistant decision 8, which claimed more than the screen
does.

**Tests that claim more than they check, noted:**
- `ResponseTypesTest` passes `PolicyDetailResponse.definition` because
  `Object` is in `java.*`. Its contents are maps, lists, strings and numbers
  today, but the test cannot see inside it.
- No frontend test renders under `StrictMode`, so the reason VIEW is
  recorded at the click is untested.
- The Register test's `/12/` checks a string the view itself holds.

**Style, not acted on:** after a save the policy list re-sorts with
`localeCompare`, which can differ from the database's collation for ids
containing `-` or `_` until a reload; trimming and blank-to-null exist only
in React.

## One theme: the frontend asserting what the backend did not say

The author's decision: fix all seven, CI first, and record them as one
theme rather than seven entries.

Defect 49 came first because it undercut the rest: CLAUDE.md §4 says CI
runs the full suite, and it ran only the Java half. The frontend's tests,
the evidence for three phases of test-first work, had run on one machine
only. A second CI job now installs from the lockfile, runs Vitest and
builds (`bc5cb18`).

Defects 43 to 48 share a cause. In each, the screen says something the
backend did not:

- **43:** a blank priority was sent as 0. The view supplied a value the
  administrator never gave, and priority 0 runs ahead of every policy.
- **44:** an account that was created was reported as not created.
- **45:** a schedule the administrator typed was replaced with the server's
  after an unrelated change.
- **46:** the administrator's own double click was reported as "changed by
  someone else".
- **47:** the backend's messages, field names and violation codes were
  replaced with fixed text. The password rule was restated, wrongly for
  multibyte passwords: bcrypt limits bytes.
- **48:** a summary left out the one number that reports lost data.

This is the fault the policy engine's attribution exists to prevent, one
layer up. The engine records which policies fired so that no effect on a
recommendation is silent or invented. The screens were doing the
opposite: inventing explanations, and staying silent about data the
backend reported.

The fix is one rule, kept in one place: `problemsOf()` in `api.js` shows
what the response says (each violation's path, message and code; each
rejected field with its reason; the error's message). Fixed text is used
only when the response says nothing, and then it names the status or the
code. Around it:

- a blank priority is sent as `null`, for the backend's `@NotNull` to
  reject;
- registration and the sign-in after it fail separately;
- only a schedule change resets the schedule box;
- a row, a toggle or a Save is disabled while its request is in flight;
- a 409 offers a Reload that fetches again;
- the import summary includes `interactionsSkipped`.

Failing tests first: `e6f5b97` (16 failing), then `960f412`. One existing
test's fixture changed with the fix: the import-already-running response
now carries the message the backend actually sends, because the screen now
shows that message rather than its own.

**Assistant decisions, for the author to confirm:**

1. On a conflict in the policy editor, Reload replaces the form with the
   stored policy and discards the unsaved edits. Resending them with the
   fresh version would apply changes made against a rule that no longer
   exists, which is the reason the toggle already refuses to retry.
2. Fixed text is still used where the response carries nothing to show,
   and then it names the HTTP status or the error code.
3. After registration succeeds and sign-in fails, the screen says the
   account was created and sends the user to sign in. It does not retry.

**Not covered:** the customer screens outside these defects still use
fixed text, for example "That could not be saved." on a like and the
sign-in form's own messages. Sign-in's single message for an unknown
email or a wrong password is deliberate on the backend (defect 14's
area) and matches what the backend says.

**Verification:** frontend 75 tests, 0 failures; Java 447, 0 failures;
the production build compiles.

## Restyle

At the author's request, after the defects: "beautify the css and make it
look good and modern". The author chose to add it to this pull request
rather than a separate one. Only `styles.css` changed: no markup, no
library, no web fonts, still the one hand-written stylesheet.

The direction was the assistant's, for the author to confirm or change:
an editorial look for a fashion catalogue. That means a warm neutral page,
white cards with soft shadows, a serif for headings, pill-shaped controls,
and a black primary button with a terracotta accent for focus and the
pressed wishlist state. Every colour, radius and shadow is a custom
property at the top of the file. The layout collapses to one column below
720 px, and animation is switched off under `prefers-reduced-motion`.

Checked in the browser as a customer: Recommendations, the product page,
Wishlist, Preferences and sign-in. The Jobs and Policies screens were not
seen, because they need an administrator sign-in; they are left for the
author's click-through. Frontend 75 tests, 0 failures; the build compiles.

## Dark mode

At the author's request. The author chose how it is switched on: it follows
the system setting by default, and the header has a Light, Dark or System
choice that is remembered on the device.

`theme.js` resolves the choice and writes `data-theme` on `<html>`. While
the choice is System it keeps following the system's setting as it
changes. The stylesheet has two palettes of the same custom properties, and
nothing outside them names a colour: the restyle's few hard-coded colours
became properties.

Failing tests first: `50680c4` (6 failing), then the implementation.

**Assistant decisions, for the author to confirm:**

1. The choice is stored in `localStorage`, unlike the token, which is in
   `sessionStorage`. A theme is a preference of the device, not of a
   sign-in, and there is nothing in it to protect.
2. An unknown stored value falls back to System. A browser that cannot
   report a preference gets light.
3. The choice is a drop-down beside "Signed in as", so it appears only once
   signed in. The sign-in page still follows the system.

**Checked in the browser:** dark on Recommendations, the product page and
Preferences. Dark is kept across a reload. Set back to System, the page
followed the pane's dark setting. Frontend 81 tests, 0 failures; the build
compiles.

## Still open

- Phase 3 clicked through in the browser as administrator, by the author.
- Explanations in the frontend, disabled for now by the author.
- §3a as a recorded deviation from the proposal: proposal line 157 says
  "incremental". Queued by the author on 2026-12-10.

## What I would do differently

*Author.*
