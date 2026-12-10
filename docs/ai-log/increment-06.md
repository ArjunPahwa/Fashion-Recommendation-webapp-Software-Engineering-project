# Increment 6 — concurrency and failure findings

> **DRAFT.** Written by the assistant from the commit history and the session
> record, for the author to correct. Sections marked *author* are the
> author's to write.

**Dates:** 2026-12-10

Theme: the findings left over from the increment 5 review, and what fixing
them turned up. Nothing new for a user to see. Every change makes an
existing path correct when two things happen at once, or when something
fails.

**Departure from the delivery plan.** The revised order in
`docs/process/delivery-plan.md` section 9 ends at item 8, which increment 5
finished. This increment is outside the plan. The author agreed to it when
choosing to open a new branch for the confirmed findings, rather than adding
them to PR #5.

## What was found, and how

At the end of increment 5 the reviewer had made four findings that nobody had
checked. Reading the code confirmed all four (defects 26 to 29). Checking
them found a fifth (30). Writing the failing test for the importer, a third
writer of profiles, found two more (31 and 32). Defect 32 was the worst of
them, and no review had seen it.

| Defect | Severity | Found by | Problem |
|---|---|---|---|
| 26 | major | Reviewer, confirmed | Reconciliation was one 18 s transaction with no lock. An interaction committed mid-run could be overwritten; a first profile created mid-run could roll the whole run back |
| 27 | minor | Reviewer, confirmed | A failure to start explanations returned a 500, although the recommendations were computed |
| 28 | minor | Reviewer, confirmed | The explanation queue had no bound |
| 29 | minor | Reviewer, confirmed | A narrow race generated the same explanations twice |
| 30 | minor | Assistant | A programming error in generation left the request PENDING indefinitely |
| 31 | major | The test for it | The importer writes profiles without the lock. In practice only an unrelated UPDATE prevented the lost update |
| 32 | major | The test for 31 | A re-import deleted every interaction of an imported customer, the demonstration account's likes and wishlist included |

## The author's decisions

| Defect | Decision | Commits (test, then fix) |
|---|---|---|
| 26 | Per-customer transactions, each taking the customer row's lock first | `b6b3a98`, then `ea7fddb` |
| 27 | Catch the failure; return the recommendations without an explanation status | `b7d4847`, then `15f5646` |
| 28 | A bounded queue; when it is full, templates at once, cached for a minute | `b7d4847`, then `15f5646` |
| 29 | Check the cache again after claiming | `b7d4847`, then `15f5646` |
| 30 | Cache templates for a minute | `b7d4847`, then `15f5646` |
| 32 | Fix by provenance, `interaction.source` set to `IMPORTED` or `LIVE`, not by special-casing the demo account. Taken before 31, because it destroys data | `fa025aa`, then `ddd774e` |
| 31 | Mirror reconciliation: a history phase in one transaction, then each profile in its own transaction under `lockById`. A lock per customer inside the import transaction was rejected, because it blocks interactions for the whole run | `344dcb7`, then `b722017` |
| Reconciliation schedule | Nightly at 03:00 UTC, enabled by default (V10). The rule is restated by what a job does: a job that replaces or destroys data is seeded disabled, and idempotent maintenance may be seeded enabled. Both imports stay disabled under that rule, for the right reason. Settles the reconciliation frequency in CLAUDE.md section 11 | see below |
| Reconciliation limit | Derived from the new measurement by the author's rule: ten times the maximum, rounded up to a whole minute. Migration V9 | `a4df9ff`, then `8c5b4fe` |

**Alternative recorded for defect 31.** The importer could write no profiles
at all and leave them to reconciliation, taking three writers down to two.
The author rejected this for now, because it changes what an import means
and what `profilesWritten` reports.

**The author's framing of defect 31**, kept in the log entry: a lost update
that is prevented by an unrelated write, which nothing names as protection
and anyone may move without a test failing, is not a property.

### Decisions the assistant made without asking

Listed for the author to confirm or overturn.

- **V8's backfill.** *Confirmed by the author.* Every existing row of an imported customer is declared `IMPORTED`. Neither kind nor date can infer provenance: the fixture build rebases imported dates forward by 2,268 days, so they are as recent as live ones. The demo account's likes from before V8 are replaced at the next import.
- **`interaction.source` has no default.** A writer that forgets to set it fails, rather than being taken as live. One test helper had to name its source because of this.
- **The new reason values** are `EXPLANATIONS_BUSY` and `GENERATION_FAILED`.
- **Templates made without asking the model** record 0 attempts.
- **The seam in `ExplanationRequests`.** A package-private hook runs between the cache miss and the claim, so the defect 29 test can put the race exactly there. Production code carries a field that only a test sets.
- **The first use of Mockito.** `RecommendationExplanationFailureTest` uses `@MockitoBean`, because no real failure can be caused on demand. Mockito was already on the classpath through the Spring Boot test starters, so no dependency was added.
- **Cron is read in UTC.** The author asked which clock 03:00 is in. It had been the host's, through the task scheduler's clock, while the scheduler's own clock is UTC. The assistant pinned it to UTC, which does not depend on where the application is deployed. The other option was a configured zone. 03:00 UTC is 04:00 in Central European winter time.
- **V5 is not edited.** The author asked for V5's comment to be amended. V5 has been applied to every existing database, and changing its text would change its checksum: Flyway would refuse to start until someone ran `flyway repair`. So the restated rule went into V10's comment, CLAUDE.md section 3a and the scheduler design, each saying that it supersedes V5's wording. V8's comment was edited, because no persistent database is known to have applied it.
- **The test reset restores the seed.** `JobAdminApiTest`'s reset sets reconciliation back to enabled and nightly, matching what the migrations seed. Every Spring test context now registers a 03:00 UTC timer, so a suite running across 03:00 UTC could see a reconciliation start mid-test. That is unlikely, and not guarded against.
- **Reconciliation's order.** It runs in customer id order, as the database sorts it, and stops between customers if interrupted.

## Constraints given

The same working rules as increment 5. Three were added:

- push early ("today's work exists on one machine");
- take the defect that destroys data first;
- record that the scheduler changed each defect's likelihood.

## Prompts and refinement

- **"A correctness property that holds by accident is not a property."** This was the author's correction to the assistant's draft of defect 31, which said a lost update "can occur". The test had in fact found something more specific: the update was held safe only by the demonstration password being re-hashed.
- **"Fix by provenance, not by special-casing the demo account."** The author made the hole general: special-casing the demo account would leave it open for any imported customer ever allowed to sign in.
- **"Give me your reasoning either way before changing it."** This was about whether `CUSTOMER_IMPORT` should be scheduled at all. The answer is in "Still open".

## Verification

### Tests written before implementation

Every fix in this increment has its failing test committed first, in a
commit of its own. The table above gives the pairs.

Defects 27 to 30 share one failing-test commit and one fix. Two tests needed
correcting before they were committed, both because they would otherwise
have passed without proving anything:

- **The interaction lock (defect 26).** The test first passed with no fix in place. Inserting an interaction takes a key share lock on the customer through its foreign key, so the test's `FOR UPDATE` blocked for the wrong reason. It now holds `FOR NO KEY UPDATE`.
- **The race (defect 29).** The test first failed only because the seam was not yet called. The seam was wired into the unfixed code, so that the test showed the duplicate itself.

### Where the assistant was wrong

- **It overstated the timer.** It told the author that the demo account's data was deleted "on the scheduler's timer". V5 seeds every job disabled and unscheduled, so that takes an administrator scheduling the job. The defect 32 entry was corrected in `36ce612`. The author's instruction to record that "these are timer-triggered now" was applied as "can now be timer-triggered", and the difference is stated here.
- **Its fix for defect 32 made another problem worse until defect 31 was fixed.** Once `LIVE` rows survived a re-import, the importer still computed profiles from the file alone. So every re-import, with no concurrency at all, left the demo account's profile without its live interactions. The test for defect 31 showed this. The fix for 31 closed it, three commits later.
- **The importer's original design** computed profiles from the history it had just written. The assistant had not noticed that this stopped being the whole history once any other writer existed.

### Reviewer

*Pending:* run on `git diff main...HEAD` once PR #5 is merged, so that the
diff holds only this increment.

## 5. Measurements

All job measurements are 10 runs on AC power in the `performance` profile,
over the real 4,982 products and 2,000 customers (`docs/measurements.md`
section 3).

| Job | Before (`13316c6`) p50 / max | After (`b722017`) p50 / max | Limit |
|---|---:|---:|---|
| `PROFILE_RECONCILIATION` | 16,945 / 18,574 ms | 813 / 1,097 ms | 4 min to 1 min (V9) |
| `CUSTOMER_IMPORT` | 3,121 / 3,381 ms | 3,680 / 4,187 ms | 1 min, unchanged |
| `CATALOGUE_IMPORT` | 230 / 365 ms | 218 / 264 ms | 1 min, unchanged |

Reconciliation is about 20 times faster. Nobody aimed for that: it came from
defect 26's per-customer transactions. The likely cause is that one long
transaction's persistence context kept growing, so every flush checked
more. That has not been verified with a profiler.

The customer import is 0.56 s slower, because its profiles are now
recomputed under the lock from the database.

Recommendation latency was not remeasured in this increment. No change here
touches the request path, except defect 27's `try` around starting
explanations.

## Still open

- **The explanation measurement**, carried over from increment 5.
- **OpenAPI documentation**, carried over from increment 5.

## What I would do differently

*Author.*
