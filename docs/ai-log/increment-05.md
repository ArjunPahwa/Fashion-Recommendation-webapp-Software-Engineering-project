# Increment 5 — recommendation API, frontend, scheduler, explanations

> **DRAFT.** Written by the assistant from the commit history and the session
> record, for the author to correct. Sections marked *author* are the
> author's to write: the retrospective is a judgement, and an assistant
> writing it would put a view in the author's mouth.

**Dates:** 2026-12-09 to 2026-12-10

Theme: from a pipeline that could rank to a system a person can use, with the
parts that hold it accountable: an endpoint and a frontend, a post-ranking
cap, the scheduler core, the explanation validator, and measurements.

## Stories in this increment

Items 5 to 8 of `docs/process/delivery-plan.md` section 8, plus the scheduler
core added by section 9.

| Item | Delivered in | Status |
|---|---|---|
| Recommendation endpoint | `f672a0e` | Done |
| Policy enable toggle, React frontend (three views, sign-in) | `99662ed`, `8dbc3df` | Done |
| Product images, clean-start fix | `75c519b`, `99d1460` | Done |
| Post-ranking phase (`CAP_PER_CATEGORY`), wired into the orchestrator | `ffcc2e2` to `60b3cfe` | Done |
| Scheduler core | `a930f20` to `5fd2f80` | Done; the blocked-too-long warning and a cancel endpoint are not built |
| Explanation validator, template fallback, async generation | `97d48b4` to `d2f7dbb` | Done; the frontend does not display explanations yet |
| Latency and job measurement | `81ac6ff` to `a721002` | Done; see section 5 |
| Job time limits from measurement | `aac6d77`, `329ba45` | Done |
| Explanation measurement | — | Deferred: no GPU |
| README | `27ee94e` | Done |
| Retrospective | — | *Author* |

Estimates against actuals: *author*.

## Design decided before implementation

Each subsystem's design was amended against the system as built, and the
amendment was committed before its failing tests:

- `docs/design/scheduler.md` §11 (`a930f20`);
- `docs/design/explanation-validator.md` §11 (`97d48b4`).

Both are dated and appended rather than edited in, so the original design
stays readable beside what changed.

### The author's decisions

Each was put as a fork with options and a recommendation, and chosen by the
author.

**Scheduler**

- **Job set.** Three jobs: catalogue import, customer import (which depends on the catalogue), and profile reconciliation. A popularity refresh was dropped, because popularity is a column from migration V2 and cannot be refreshed from interactions.
- **Reconciliation has no dependency.** The design's rule is "a dependency must have succeeded since this job last succeeded". That fits a derived artefact and does not fit a job whose input is the passage of time. Recorded as defect 15, a specification error found by review.
- **Execution and triggers.**
  - Jobs run one at a time.
  - A trigger that is queued returns 202. Any other trigger returns 409 with the SKIPPED run, and that includes a disabled job.
  - A manual trigger is skipped on the same terms as a timer.
- **Provisional values.** Heartbeat 10 s, stale threshold 60 s, tick 5 s, and job time limits of 5, 10 and 10 minutes, all to be replaced by measurement.
- **Job time limits from measurement.** Ten times the largest of ten measured runs, rounded up to a whole minute: 1, 1 and 4 minutes (migration V6). This was chosen over 3× the maximum, which would trip on the unmeasured first import, and over keeping the old values, which would detect a hang only after 10 minutes.

**Explanations**

- **What was built.** The core and async generation, with no persistence of recommendations. Results live in a Caffeine cache keyed by a hash of the evidence.
- **Rule 5.** A zero count must be acknowledged in words, with a phrase, never stated as the numeral 0.
- **Ollama.** It runs on the host rather than in Compose. The default model was first `qwen2.5:7b` and changed to `qwen2.5:3b` (`fb37b1d`), so the design names the model that is installed and would be measured.
- **Cache life.** Results produced while the model was unavailable expire after one minute rather than 24 hours (`c8cc029`, `d2f7dbb`).

**Measurement**

- The conditions:
  - percentiles, not means;
  - 1,000 warmed runs, the standard set by the FAISS measurement in increment 4;
  - the real catalogue;
  - the harness committed as a script.
- Policy cost is measured as the difference between a run with policies and one without.
- The explanation measurement was deferred for want of a GPU. The read timeout and the validation rates are marked provisional rather than estimated.
- The comparison against `qwen2.5:7b` was dropped and is recorded as a limitation.

### Decisions the assistant made without asking

These are listed so the author can confirm or overturn them. None was put as
a fork, and each is one a reader could ask "why?" about.

- **Temperature 0 and seed 42** for Ollama. The seed was added test-first in `81ac6ff` and `d4cb5fb`, under the author's measurement conditions. The value 42 itself is arbitrary.
- **Unknown product.** A product id the catalogue does not hold, passed to the explanations endpoint, returns 404.
- **Disabled job.** A trigger on a disabled job returns 409, with the reason `DISABLED` on the SKIPPED run.
- **Failed dependency.** A run blocked because its dependency failed is recorded with the reason `DEPENDENCY_FAILED`.
- **Measured policies.** The latency run uses three representative policies: a hard exclusion of purchased products, a soft boost of 0.1 on upper-body garments, and a post-ranking cap of three per group.
- **Percentile method.** Percentiles are nearest-rank.

## AI tooling used

| Tool | Used for |
|---|---|
| Claude Code (Opus) | Design amendments, failing tests, implementation, measurement harness, this draft |
| `reviewer` agent | *Pending:* to run on `git diff main...HEAD` before the PR |

## Constraints given

The handoff at the start of the session restated working rules, which held
throughout:

- run the suites through `scripts/t.sh` and `scripts/f.sh`;
- write commit messages to a file, never in a heredoc;
- add no attribution trailers;
- never touch the research folder;
- commit failing tests before their implementation;
- put design decisions to the author.

CLAUDE.md was not changed in this increment.

## Prompts and refinement

The corrections that mattered:

- **"Show me the log; if the failing tests did not come first, say so plainly — don't reconstruct it."** Asked of the scheduler, after `git add -A` had twice swept a test and its implementation into one commit in earlier work. The scheduler's history shows the order held:
  - `4e285b8` failing tests;
  - `9d126bc` a separate correction to two of them;
  - `5fd2f80` the implementation.
- **"Report the total."** The last test log held one package's run, 37 tests. The author asked for the full suite, because a new migration and new beans affect every Spring context.
- **On measurement:** "If a measurement can't justify the number, say so and leave it provisional rather than dressing a guess as a finding." This shaped every value in `docs/measurements.md`, and led to discarding runs rather than reporting them.
- **The model.** The author first chose to pull `qwen2.5:7b` and compare it with the 3b. They then reversed that, on the grounds that the download was not worth the time once the design named the 3b. The reversal and its reason are recorded in `docs/measurements.md` section 5.

## Verification

### Tests written before implementation

Every pair below is a failing-test commit followed by its implementation:

| Failing tests | Implementation |
|---|---|
| `99662ed` (backend toggle only) | `8dbc3df` (toggle, plus the whole frontend: see below) |
| `ffcc2e2` | `14905cc` |
| `e9be94f` | `60b3cfe` |
| `4e285b8` (corrected in `9d126bc`) | `5fd2f80` |
| `7024c8a` (corrected in `7f91474`) | `f2a47b8` |
| `c8cc029` | `d2f7dbb` |
| `81ac6ff` | `d4cb5fb` |
| `351f142` | `50b4a8a` |

**Exceptions.** The history cannot show test-first for four commits. The
first draft of this log named only the first of them; the reviewer found the
other three.

- `f672a0e`, the recommendation endpoint, holds its tests (`RecommendationApiTest`, 267 lines) in the same commit as the controller.
- `8dbc3df` holds the whole React frontend together with its Vitest tests: 24 files and 4,228 lines. The failing-test commit paired with it, `99662ed`, covers only the backend toggle.
- `75c519b` holds the product-image feature (`ProductImageController`, `ProductImage.jsx`) in the same commit as its tests.
- `99d1460` adds `ConfigurationCompletenessTest` after the fix it checks, which went in with `75c519b`.

For those stories the test-first claim is not supported.

The full suite is 393 tests, 0 failures. It passes with no live model: during
a full run, Ollama's request log showed zero requests. The service could not
be stopped from the session, so this was checked through the log rather than
with Ollama down.

### Where the assistant was wrong

Recorded because these are the evidence that verification was real.

- **`f2a47b8` was incomplete.** It left out the test properties that declare the Ollama timeouts, so the commit alone does not pass on a clean checkout. It was fixed in `946f6f7`, and that commit's message says so.
- **The first latency figures were reported, then withdrawn.**
  - What was reported: an orchestrator p95 of 9.2 ms and an HTTP p95 of 20.4 ms, given to the author before they were checked.
  - First flaw: every HTTP request queued an explanation, so the model was generating on the same CPU. Fixed in `ba7f9f9`.
  - Second flaw: the power state was not recorded, and a later pair of runs came out four times slower on battery in `power-saver`. Every figure from 2026-12-10 morning was discarded, and `measure.sh` now refuses to run under those conditions.
- **A seed assertion that depended on test order.** `JobAdminApiTest`'s update helper always sent `maxDurationMs: 600000`, which overwrote the catalogue job's seeded limit. The seed assertion therefore passed only if it ran first. Found while writing the limit test, and fixed in `aac6d77`.
- **Two test errors in the scheduler, two in the explanations.**
  - The state-machine edge count was wrong (defect 16).
  - A key was missing from the test properties (defect 17).
  - A cache test counted retries when it meant regenerations (defect 18).
  - Each was corrected in its own commit, so the failing-test commits stay as written.

### Reviewer and adversarial tester

**`reviewer` agent**, run on `git diff main...HEAD` (35 commits) on
2026-12-10. PR #4 was merged before its findings were recorded here, which is
out of the order in CLAUDE.md section 9a. They are recorded on
`increment/05-review-findings`.

It found no violation of the service boundary:

- the frontend calls only `/api/**`;
- the validator, not the model, decides;
- no secrets are committed;
- every admin endpoint is restricted to `ADMIN`;
- `JobStore`'s SQL is parameterised;
- Caffeine is the only dependency added, and it is the one section 10 lists.

Each finding below was checked against the code before being recorded.

| Defect | Finding | Checked |
|---|---|---|
| 19 | A timed-out job keeps running, and its retry overlaps it | Confirmed in the code |
| 20 | A retry can be stranded in `FAILED` by a trigger between two writes | Confirmed in the code |
| 21 | The validator passes fabricated counts stated in words, and counts attached to the wrong attribute | Confirmed: the parser accepts an empty `claims` list, and rule 3 sees digits only |
| 22 | No failure handling or timeout around sources, while four documents say it exists | Confirmed |
| 23 | Policy-engine and explanation types serialised to HTTP, against section 2b | Confirmed |
| 24 | `DEMO_EMAIL` and `DEMO_PASSWORD` silently dropped | Confirmed in the `75c519b` diff |
| 25 | Unbounded retry settings overflow the backoff | Confirmed |

**Recorded, not yet checked:**

- **The explanation queue is unbounded.** The worker is a single-thread executor, so any customer can queue generations without limit by varying `limit` or the product order.
- **Reconciliation holds row locks for its whole run.** It is one transaction over all 2,000 profiles, so for about 17 s a customer's interaction can block or collide with it.
- **`explanations.start()` runs synchronously inside the recommendation request.** It is not wrapped, so an exception there would fail the response. Whether it can throw there is unconfirmed.
- **A duplicate-generation race.** A small check-then-act race in `ExplanationRequests` can generate the same key twice.

**Observations against CLAUDE.md itself:**

- **Logging.** There is no correlation id anywhere, and policy decisions are not logged (section 7).
- **The no-annotation rule.** Section 2's clarification names the deciding classes only for `policy`, so whether `RecommendationOrchestrator`, which is `@Service`, honours the rule is ambiguous.
- **V6.** The migration does not increase `version`.

**Fixing the review findings.** All seven defects were fixed on
`increment/05-review-findings`. Each fix was put to the author as a fork
first, then built with its failing test committed before the fix:

| Defect | Author's decision | Failing test, then fix |
|---|---|---|
| 19 | The scheduler waits for a timed-out worker to exit, rather than relying on jobs to honour interruption | `b1eba5a`, then `aa87991` |
| 20 | The two moves of a failed attempt commit in one transaction, rather than widening the index | `45d2d83`, then `e3c3661` |
| 21 | The server fills in every number (design section 12): the model writes placeholders for values and counts, the claims array is dropped, and numbers and vague amounts are forbidden | Design `6517bd3`; tests `08eb4dc`; fix `96bcbf2` |
| 22 | Sources run concurrently with time limits, 140 ms each within a 150 ms budget: ten times the slowest measured maximum | `284075e`, then `52b5bb7` |
| 23 | Records from another layer are forbidden in a response; enums are allowed, and CLAUDE.md section 2b now says so | `ae97ea4`, then `d789f58` |
| 24 | `DEMO_EMAIL` and `DEMO_PASSWORD` are restored | `b858fea`, then `4bc3e76` |
| 25 | At most 10 attempts and 3,600 s of backoff, enforced by the API, the code and the database | `e6569fc`, then `ede7c7f` |

Two of the fixes taught something the review had not:

- **Defect 19.** The first version of the fix checked the worker's `Future`, and the new test still failed. A cancelled `Future` reports itself done at once while its thread keeps running, so the worker now signals its own exit.
- **Defect 23.** The architecture test written for it found twelve enum fields beyond the two records the reviewer named. Which of them counted as leaks was put to the author rather than decided.
- `adversarial-tester`: *not run in this increment. Author: decide whether to run it on the scheduler or the validator before the PR.*

### Defects logged

Rows 13 to 18 of `docs/defect-log.md`. Defect 14 (the admin seeder checks
whether *any* administrator exists, not the configured one) is logged and
deliberately left unfixed.

## 5. Measurements

All figures, conditions and caveats are in `docs/measurements.md`; this
section records what happened.

**Results.** The runs used 1,000 requests after 200 discarded warm-up
requests, the real catalogue, and AC power in the `performance` profile.

| | p50 | p95 | p99 |
|---|---:|---:|---:|
| `GET /api/recommendations`, three policies | 9.8 ms | 15.1 ms | 22.3 ms |
| The same, no policies | 8.5 ms | 12.4 ms | 13.8 ms |

- The p95 uses 3% of the 500 ms budget.
- The policy stages differ by 0.026 ms at the median. The larger request-level difference comes from one run per condition and is read as noise, not as the engine's cost.
- Job maxima over ten runs were 0.37 s for the catalogue import, 3.4 s for the customer import and 18.6 s for reconciliation. The import runs were re-imports only; a first import into an empty database was not measured.

**How the numbers were nearly wrong.** Three runs were discarded before these:

1. **The model shared the CPU.** The script gave the live Ollama URL to every part, so each measured HTTP request queued a generation. Fixed in `ba7f9f9`.
2. **The machine was throttled.** A rerun came out four times slower, on battery in `power-saver` with the cores at 400 to 800 MHz. `measure.sh` now refuses those conditions and records the power state.
3. **The first figures were reported too early.** Nothing recorded the power state of the first run, so its figures were withdrawn rather than kept. They had already been reported to the author before they were checked.

The policy-cost arithmetic was also wrong in the first draft of
`docs/measurements.md`. It was corrected before commit.

**Explanations: deferred.** One exploratory call on the CPU took 217 s for
20 products against a 120 s read timeout. It was one sample with a
hand-written prompt, so it settles nothing. The read timeout and the
validation rates are marked provisional in `docs/measurements.md` section 4
and in explanation design §11.3, with the scripted run that will settle
them.

## Still open

- **The explanation measurement.** It settles the read timeout and the first-attempt, retry and fallback rates.
- **Four reviewer findings not yet checked:**
  - the unbounded explanation queue;
  - reconciliation's row locks;
  - `explanations.start` running synchronously inside the recommendation request;
  - a duplicate-generation race in `ExplanationRequests`.
- **An explanation programming error shows as `PENDING` indefinitely.** Each poll retries and fails the same way, rather than falling back to a template. This is an observation, not a decision.
- **OpenAPI documentation.** CLAUDE.md section 7 requires it, and `springdoc-openapi` is in the section 10 dependency list, but it was never added. Found while writing the README.
- The frontend does not display explanations.
- The blocked-too-long warning is not built, and there is no cancel endpoint.
- Defect 14.

## What I would do differently

*Author.*
