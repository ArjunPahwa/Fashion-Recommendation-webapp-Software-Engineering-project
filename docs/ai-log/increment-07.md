# Increment 7 — the author's decisions on the increment 6 review

> **DRAFT.** Written by the assistant from the commit history and the session
> record, for the author to correct. Sections marked *author* are the
> author's to write.

**Dates:** 2026-12-10

Theme: the author's decisions on what the increment 6 review left open
(defects 34, 35 and 36, and CLAUDE.md's profile model), and one new defect
(37) that the author found while recreating their development database.

**Departure from the delivery plan.** Like increment 6, this increment is
outside `docs/process/delivery-plan.md`. It exists because the author settled
open review findings and asked for them to be implemented.

## The author's decisions

- **Defect 37: a merged migration is never edited.** V8's comment was
  edited after merge, which breaks every database that already applied it
  while fresh ones, the suite and CI stay green. The author put it in the
  same class as defects 13 and 14. The rule is now in CLAUDE.md section 9:
  corrections become a new migration, or go in the design documents. The
  author recreated their development database rather than repairing it,
  because the pom has no Flyway plugin.
- **Defect 34: no cron timers in tests.** A property,
  `app.scheduler.timers-enabled`, defaults to true and is set false in the
  test configuration. The author rejected per-class cron clearing because
  the first test class that forgets it would undo it. The author also asked
  for one test with timers on, or nothing would cover registration at all:
  `SchedulerTimersTest`.
- **Defect 35: reconciliation continues past a failing customer.** Failures
  are collected and named in the run record. The run is not reported as
  succeeded. There is no "completed with failures" state, so it is FAILED,
  with the failed ids in the message.
- **Defect 36: imports refuse to overlap.** The import transaction starts
  with `pg_try_advisory_xact_lock`, keyed on the import type, and a second
  import is refused with 409 "an import is already running" instead of
  waiting. The scheduler's one-active-run index stays. The author's reason
  is that the guard belongs in the operation, which is what the root cause
  says. It also ends the second reliance on the demo row's accidental
  protection.
- **Profiles are rebuilt from history.** CLAUDE.md sections 3a and 10 now
  say so, with the author's reasons:
  - time decay changes every term's weight as time passes;
  - an incremental update would have to re-decay on every write and would
    accumulate floating-point error;
  - a rebuild is the same for the same history, whatever the order;
  - all 2,000 profiles rebuild in 1,097 ms.

  The epsilon-agreement test requirement became the order-independence test
  that already existed.

### Decisions the assistant made without asking

Listed for the author to confirm or overturn.

- **The lock covers the catalogue import too.** The decision said "keyed on
  the import type", which the assistant read as covering both importers,
  with one key each: `CATALOGUE_IMPORT` and `CUSTOMER_IMPORT`. The two types
  do not exclude each other.
- **The key is `hashtext(type)`.** It is a 32-bit hash of the type's name, so
  any other advisory lock in the database could in principle share a key.
  This code takes no other advisory lock.
- **The lock covers only the customer import's first phase.** It is a
  transaction lock, and the profile phase runs in its own per-customer
  transactions after the first commits. Two imports can therefore overlap
  in their profile phases. Each of those writes is a rebuild under the
  customer lock, so an overlap repeats work but loses nothing.
- **A scheduled import that meets an HTTP import fails its attempt** with the
  same message and goes through the normal retries. It is not skipped.
- **A reconciliation that fails is retried in full.** It is FAILED, not
  FAILED_TERMINAL, so the scheduler's retry runs every customer again. A
  customer that always fails exhausts the retries and ends the run as
  FAILED_TERMINAL, with every other customer reconciled on each attempt.
- **Defect 35 was not extended to the importer's profile phase.** It still
  stops at its first failure. The decision named reconciliation.
- **The failure in `ReconciliationFailureTest` is simulated** with
  `@MockitoSpyBean` on the profile repository. No real fault can be caused
  for one customer on demand: a product with no vector is skipped, not an
  error.
- **The 409 body is fixed text.** It reads "an import is already running",
  with error code `import_already_running`. It does not name the type.
- **The cap is 20 ids.** The author asked for "the first N ids". 20 is a
  display limit, not a measurement.
- **Wording added to CLAUDE.md beyond the author's reasons.** The assistant
  added that an incremental update would have to keep an unnormalised sum,
  because the stored profile is normalised, and that the document described
  the incremental model until the increment 6 review found the
  disagreement.

## Constraints given

The standing constraints from increment 6 still apply. The author added
these:

- A merged migration is never edited, not even its comments.
- Design decisions remain the author's. The retrospective and the
  assistant's nine decisions from increment 6 are the author's to confirm,
  and this increment leaves them alone.

## Verification

### Tests written before implementation

Each fix had its failing test committed first, and each test failed for the
reason it names:

| Defect | Failing-test commit | Fix commit | How it failed |
|---|---|---|---|
| 34 | `1222718` | `7bc1f6b` | Timers switched off still registered; the admin API test registered one |
| 35 | `590266c` | `9c95fc9` | `DataAccessResourceFailureException` ended the run; the run record did not name the customer |
| 36 | `c1fab22` | `9b6bdb2` | Both imports returned 200 while another session held their lock |
| 38 | `bf244b6` | `51dd8c0` | The impossible run was reported as 12 failures; the message had no types and no cap |

`SchedulerTimersTest` passed before the change, and was meant to: it covers
behaviour that had to survive the change.

Full suite at the end: 444 Java tests, 0 failures; frontend 20 of 20.

### Reviewer

The reviewer agent ran on `git diff main...HEAD` at `8790fa1`, before the
pull request was opened. It found no service-boundary violation and no edited
migration. It confirmed that each new test fails without its fix, that the
advisory lock is inside the import transaction in both importers, and that
the two `hashtext` keys are distinct (1523657023 and -815489206).

| # | Severity | Finding | Outcome |
|---|---|---|---|
| 1 | major | The defect 35 change hides the cause when every customer fails. Product vectors are in memory only and are loaded by a catalogue import. After a restart with no import, each nightly reconciliation opens 2,000 transactions, fails each one, and writes about 75 KB of ids to `job_run.message`, without the cause ("No catalogue has been imported yet"). This repeats on all three attempts. `ProfileReconciliationJob`'s Javadoc still describes the old behaviour | Fixed by the author's option A as defect 38 (`bf244b6` test, `51dd8c0` fix): a precondition check before the loop, exception types beside ids, the message capped at 20 ids and a total |
| 2 | minor, suspected | `catch (RuntimeException)` could swallow an exception caused by the scheduler's cancel-interrupt, so an abandoned attempt keeps going beside its retry. It needs a call that clears the interrupt flag; Hikari restores it | Ruled out: `interruptStopsTheRun` (`86ced6a`) passes as the code stands, and fails with the loop's interrupt check removed |
| 3 | minor | No test checks that the import lock lasts the whole transaction | Fixed, `1d74caf`: `ConcurrentImportTest.lockLastsTheTransaction` |
| 4 | minor | The customer import's lock covers only its history phase | Documented in `ImportLock`, `1d74caf`. The reviewer traced the overlap and found it harmless |
| 5 | minor | Two test cleanups left `job_definition` unlike the seed | Fixed, `1d74caf` |
| — | style | Fully qualified logger; disabled timers not logged | Fixed, `1d74caf` |
| — | style | No test drives an HTTP schedule update through to the timers. `SchedulerTimersTest` calls `JobAdministration.update` directly | Fixed, `7a4c223`: the test saves the schedule over HTTP. It fails with the update's `timers.register` call removed |

**Underflow, checked at the author's request.** A history in which every term
has decayed is guarded twice in `ProfileCalculator.compute`:
- a weight that underflows to exactly 0 is skipped, so a history with nothing
  left contributes nothing and gives no profile;
- a sum that is tiny but not zero fails `!(norm > MINIMUM_NORM)`, which also
  catches NaN, and gives no profile rather than a division by almost zero.

`fullyDecayedHistoryGivesNoProfile` covers it. With a 90-day half-life the
cut-off falls at about 40 half-lives: roughly 3,300 days for views and 3,600
for purchases. No defect was logged.

**On CLAUDE.md, for the author.** Decay is `0.5^((now - t)/h)` with one
`now` shared by every term. Moving `now` multiplies every term by the same
factor, and normalising removes it. So rebuilding a profile later gives the
same vector, apart from float rounding, the clamp on future dates, and the
cut-off once every term has decayed to almost nothing. The first reason now
in section 3a, "decay changes every existing term's weight", is true of
absolute weights but not of relative ones. The nightly job therefore
corrects history and catalogue changes, not decay, and section 11's "drift
matters over days" needs the same look.

The author accepted the point. Sections 3a and 11, `docs/measurements.md`
section 3 and the scheduler design were rewritten in `c28a1ca`. V10's
comment repeats the old reason ("profile drift matters over days") and is
left as it is: it is merged, and a merged migration is never edited
(defect 37).

### Final review

The reviewer ran a second time on `git diff main...HEAD`, focusing on the
changes since `8790fa1`. It found no violation of sections 1, 2b, 3 or 5.

**This is where the increment stops, by the author's decision.** The findings
below are logged as defects and deliberately not fixed. That is a stopping
decision, not an oversight.

| # | Severity | Finding | Defect |
|---|---|---|---|
| 1 | minor | The interrupt test passes for any failure before the interrupt, not only for the right reason | 39 |
| 2 | minor | The scheduler design's job table has a stale dependency and a FAISS row. Nothing links a catalogue reload to reconciliation, although CLAUDE.md now gives reloads as a reason the job exists | 40 |
| 3 | minor | The capped message can hide the main cause if it is not among the first 20 failures | 41 |
| 4 | low | With no catalogue loaded, reconciliation fails even with no customers, and every retry fails the same way | 42 |
| 5 | low, process | This log said findings were open after they had been fixed | Corrected in this commit |
| — | style | `heldBySomeoneElse` checks for any holder, not specifically another session; the disabled-timers log line has no test | Not logged |

## Still open

- **The explanation measurement**, carried over from increment 5.
- **OpenAPI documentation**, carried over from increment 5.
- **Defects 39 to 42**, deliberately not fixed (above).
- **Increment 6's retrospective and the assistant's nine decisions**, which
  are the author's.

## What I would do differently

*Author.*
