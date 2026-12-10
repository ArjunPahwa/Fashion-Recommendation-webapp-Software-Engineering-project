# Defect Log

Every defect found in AI-generated code, recorded when it is found.

This is the primary Verification & Validation artifact for the project report.
The brief asks how AI output was verified; this table is the evidence. It
cannot be reconstructed later from memory — add a row at the time, even a
rough one.

Record the defect whatever found it: a failing test written first, the
`reviewer` agent, the `adversarial-tester` agent, your own reading, or a bug
that surfaced at runtime.

| # | Date | Increment | Component | How found | Defect | Severity | Fix | Root cause |
|---|---|---|---|---|---|---|---|---|
| 1 | 2026-12-04 | 1 | `pom.xml` | Build failure | `org.testcontainers:postgresql` and `:junit-jupiter` declared with no `<version>`; Maven refused to read the project | major | Removed Testcontainers; migration tests run against a real PostgreSQL database and CI uses a service container | Outdated library knowledge — Spring Boot 3's parent manages Testcontainers versions, Boot 4.2's does not |
| 2 | 2026-12-04 | 1 | `CustomerRegistrationService` | Manual review | `existsByEmailIgnoreCase` then `save` is a read-then-write; concurrent registration of one email lets both pass the check, and the loser's `DataIntegrityViolationException` was unhandled, returning 500 instead of 409 | major | Catch `DataIntegrityViolationException` and rethrow as `DuplicateEmailException`; use `saveAndFlush` so the constraint fails inside the try block rather than at commit | Check-then-act race; the uniqueness guarantee lives in the database index, not in the pre-check |
| 3 | 2026-12-04 | 1 | `SchemaMigrationTest` | Pre-emptive review | **Withdrawn — not a defect.** AssertJ was assumed unavailable in test scope; it is in fact present transitively via the per-technology test starters, as `CustomerRegistrationIntegrationTest` demonstrates | — | None needed; the JUnit 5 assertions were kept as they were already written | Over-correction: an unverified assumption about Boot 4 led to avoiding a library that works. Recorded rather than deleted, because a false positive is also a finding about AI-assisted verification |
| 4 | 2026-12-04 | 1 | `AuthenticationFlowTest` | Compile error | `Cannot resolve symbol 'AutoConfigureMockMvc'` — imported from `org.springframework.boot.test.autoconfigure.web.servlet` | major | Import corrected to `org.springframework.boot.webmvc.test.autoconfigure`; the `spring-boot-starter-webmvc-test` dependency was already present | Outdated library knowledge — Boot 4's modularization moved the slice annotations into per-technology test modules |
| 5 | 2026-12-04 | 1 | `AuthenticationFlowTest` | Test failure | Context failed to load: `Failed to determine a suitable driver class`. The test declared no Testcontainers container and no datasource, while the three pre-existing test classes each declared their own | major | Introduced `AbstractIntegrationTest` holding one container and one set of annotations; all integration tests extend it | Incomplete context when generating the test: the existing test classes were not inspected first, so their per-class container pattern was neither followed nor replaced |
| 6 | 2026-12-04 | 1 | test suite | Review during defect 5 | Three test classes each started their own PostgreSQL container, and one used `RANDOM_PORT` while others used the default web environment, producing three application contexts and three containers for one suite | minor | Same fix as defect 5; all classes now share one cached context | Duplication that accumulated because each test class was written in isolation |
| 7 | 2026-12-04 | 1 | `AbstractIntegrationTest` | Test failure | The shared container used `@Testcontainers` + `@Container`, which is a per-class lifecycle: a new container started for each test class while Spring reused its cached application context, so the datasource kept pointing at the first container's port after it had been stopped. Later classes failed with `Connection to localhost:32789 refused` after 30-second Hikari timeouts | major | Replaced with the singleton-container pattern: a static field started in a static initialiser, no lifecycle annotations, cleaned up by Ryuk at JVM exit. Verified: 28 tests pass, one container, suite time 4m44s to 8.8s | Fix for defects 5 and 6 was introduced without accounting for the interaction between two independent lifecycles — JUnit's per-class container and Spring's cross-class context cache |
| 8 | 2026-12-07 | 3 | `ConditionField` | Review while building validation | The field registry held 14 fields where `docs/design/policy-engine.md` section 3.2 specifies 16: `context.season` and `context.request_type` were absent, so the specification's own worked example — boost dresses in summer — could not be expressed at all. No test caught it because no test used those fields | major | Both fields added and resolved from `EvaluationContext.Request`; `ContextFieldTest` now asserts the registry size against the specification and exercises the worked example in and out of season | Implementation diverged from a written specification and nothing compared the two. The exhaustive switch protects against *adding* a field without resolving it, but nothing protected against *omitting* one |
| 9 | 2026-12-07 | 3 | `config.SecurityConfiguration` | Reading a passing test run's log | Spring Boot auto-configures an in-memory user with a random password, logged at every startup, because the application declares no `UserDetailsService`, `AuthenticationProvider` or `AuthenticationManager` bean — authentication is done directly in `AuthenticationService`. Not currently exploitable: no `httpBasic` and no `formLogin`, so no filter consumes a username and password, and the fallback is `denyAll`. It is a latent fault, not a live one — adding `httpBasic()` for one debugging session would make that account live immediately, with its password already in the logs | minor | **Open.** Fix is to declare a `UserDetailsService` that resolves nobody, which makes the auto-configuration back off, plus a test asserting no `InMemoryUserDetailsManager` bean exists. Deferred against the remaining time budget, deliberately and with the user's decision, not forgotten | Not an AI error and not a specification error: an unexamined framework default. `CLAUDE.md` section 5 states the security rules the code must follow but says nothing about what the framework switches on by itself |
| 10 | 2026-12-08 | 4 | `customer.CustomerImporter` | Integration test run | Seven tests failed with a foreign key violation on `interaction.customer_id`, for customer rows created three lines earlier in the same method. Cause: `CustomerRepository.save` only queues an insert in Hibernate's persistence context, which flushes at commit, while the interaction rows are written with `JdbcTemplate`, which reaches the connection immediately. The JDBC statements therefore ran before the customer rows existed | major | Fixed by an explicit `customers.flush()` at the point where the two mechanisms meet, with a comment saying why. The mixing itself is kept deliberately: the real import writes 53,509 interaction rows, which belongs in a JDBC batch rather than in 53,509 entities | **A fifth root cause: an ordering assumption across two persistence mechanisms in one transaction.** `save` was read as "written" when it means "queued". Not a library-version problem and not a specification divergence — a wrong mental model of when work actually happens |
| 11 | 2026-12-08 | 4 | `policy.ConditionEvaluator` | My own test harness, before the code reached the repository | The evaluator dereferenced a candidate's product without a null check, so every PRE_RETRIEVAL evaluation threw a `NullPointerException`. PRE_RETRIEVAL runs before any candidate exists and passes a null candidate by design, which is exactly the case the class documents itself as handling. Its stated contract is that it never throws: a condition that cannot be decided is false. The whole source-selection scope was therefore unreachable | major | Fixed with four null guards, at the product dereference, in `matchesSource`, in the candidate source rank and in the provenance score helper, plus a test evaluating every one of the 18 registry fields against a null candidate | **A contract stated in prose and not asserted anywhere.** The class said "never throws" in its own Javadoc and no test checked it. The 18-field registry is closed, so the test that now exists enumerates it: the next field added is covered the day it is added |
| 12 | 2026-12-09 | 4 | `orchestration.RecommendationOrchestrator`, `orchestration.RecommendationOrchestratorTest` | Compiler, then a failing assertion | `ADJUSTMENT_CAP` was specified in `docs/design/policy-engine.md` section 4.3 and never wired into the running system — the only caller that supplied one was a unit test with its own constant, so the orchestrator did not compile. Supplying a cap then failed `softPolicyReorders`, which boosted a product by 1.0 and asserted it leads. That assertion can only pass with no cap at all: the test and the design document specified opposite behaviour, and both were in the repository | major | Cap wired at 0.2 with the basis recorded in a comment and in `docs/prompts.md`. The test was rewritten to assert that a boosted product rises and clears the rank above it rather than that it leads, and a second test asserts that two magnitudes above the cap produce identical lists — which is the only observable content of a clamp | **A specification divergence between a document and a test, with no code in between to make them disagree.** The test was written first against section 4.4 (soft policies reorder) without reading section 4.3 (the total is clamped). The fixture hid it: with three products, rank fusion rescales to gaps of 0.49, so no cap below 0.49 can move anything and the test could only ever pass or fail on the cap's existence. The pool size was load-bearing and undeclared |
| 13 | 2026-12-09 | 5 | `src/main/resources/application.properties` | Starting the application in a terminal that had not been used before | `app.catalog.fixtures` is read with `@Value` and had no default and no entry in the main properties -- only in the test properties. The application therefore could not start from a clean checkout: `PlaceholderResolutionException: Could not resolve placeholder 'app.catalog.fixtures'`. Every earlier run had worked only because that shell happened to carry `APP_CATALOG_FIXTURES` | major | Given a default of `data/artifacts`, where `scripts/build_fixtures.py` writes. A missing directory is now an import that finds no files, which is recoverable, rather than an application that will not boot. `.env.example` and `scripts/dev.sh` were added so that the configuration a person needs is in the repository rather than in one terminal's history | **Configuration exercised only by tests that supply their own values.** The suite was green through this: `src/test/resources/application.properties` sets the property, so no test ever resolved the main file. 269 passing tests said nothing about whether the application starts |
| 14 | 2026-12-09 | 5 | `config.AdminAccountSeeder` | Signing in with the configured administrator and being refused | The seeder's idempotency check asks whether *any* administrator exists, not whether the *configured* administrator exists. An admin row left from an earlier run made it log `An administrator already exists; skipping admin seeding` and ignore `ADMIN_EMAIL` and `ADMIN_PASSWORD` entirely. The configured credentials then fail to sign in, with nothing in the log saying they were disregarded | minor | **Open.** The fix is to seed when no administrator with the configured email exists, and to log plainly when a different administrator is already present. Deferred against the remaining time, deliberately | Same root cause as defect 13, from the other direction: a configuration value that appears to take effect and does not. It is the same class of fault as a policy that validates and never fires, which is the fault this whole project exists to make impossible -- in the policy engine it is guarded by attribution and by `loadEnabled` reporting what it skipped, and in the application's own configuration it was not guarded at all |
| 15 | 2026-12-10 | 5 | `docs/design/scheduler.md` sections 1 and 4.1 | Manual review while choosing the job set | The dependency rule -- a dependency must have succeeded *since this job last succeeded* -- is right for a derived artefact and wrong for profile reconciliation, whose input is the passage of time. Section 1 made reconciliation depend on embedding generation, so a nightly reconciliation would have run once and then stayed `BLOCKED` until somebody regenerated embeddings | major | Section 11.2 of the design: reconciliation has no dependency, by the author's decision. Its real precondition, vectors in memory, is checked when it runs, and its absence is a failed attempt with a message | **My own specification error**, and the first in this log. The rule was written for the index rebuild and then applied to every dependency without asking whether each one had the same shape. Found only because the job list had to be redone after the Python service was dropped |
| 16 | 2026-12-10 | 5 | `scheduling.JobStateMachineTest` | Test failure, once the implementation ran | The test asserted the section 2.1 diagram has eleven edges; it has twelve. The transcription of the diagram as data was correct, and the hand count written beside it as a check was not | minor | Corrected to twelve in a commit of its own, so the failing-test commit stays as written | A redundant check written by hand rather than derived. The count added no information the transcription did not already hold, and was the one part of the test that could be wrong independently of it |
| 17 | 2026-12-10 | 5 | `src/test/resources/application.properties` | Context failed to load, every integration test erroring | `SchedulingConfiguration` injects `app.scheduler.tick-ms`, declared in the main properties only. The test `application.properties` *replaces* the main file on the classpath rather than layering over it, so the key was unresolved under test | major | Declared in the test properties too | Same mechanism as defect 13 seen from the other side: there, a key only the test file declared; here, a key only the main file declared. `ConfigurationCompletenessTest` guards the main file and cannot guard this direction, because the failure is loud -- every integration test errors -- so it costs a run, not a release |
| 18 | 2026-12-10 | 5 | `explanation.ExplanationRequestsTest` | Test failure, once the implementation ran | The cache-miss test counted model calls and expected two. After the simulated purchase, the scripted model still returned the old count, which the validator correctly rejected, so the workflow retried and made four calls. The test was measuring retries when it meant to measure regeneration | minor | Counts first attempts instead, in a commit of its own | A test double that was not updated with the scenario it served: the evidence changed and the canned answer did not. The validator catching the stale answer is the subsystem working, and is the same failure it exists to catch in a real model |
| 19 | 2026-12-10 | 5 | `scheduling.JobScheduler` | Reviewer agent | On timeout the scheduler calls `work.cancel(true)`, records `TIMED_OUT` and schedules a retry, but cancelling only interrupts the worker thread. None of the three jobs checks for interruption: each is one `@Transactional` JDBC or JPA call. The timed-out attempt keeps writing while the retry starts on a new worker, so two runs of one job overlap, and the unique index cannot stop it because the first row is no longer `RUNNING`. V6's tighter limits make this more likely: a first import into an empty database was never measured. The README's "duplicate runs are prevented in the database" is false in this case. The only timeout test uses `Thread.sleep`, which does respond to interruption, so it cannot catch this | critical | Fixed in the scheduler, by the author's choice over making jobs honour interruption: each job's latest worker is tracked, and a due retry waits, still `PENDING`, until it has exited. The first attempt at the fix checked the worker's `Future`, and the new test still failed, because a cancelled `Future` reports `isDone()` at once while its thread keeps running; the worker now signals its own exit. Test: `JobSchedulerTest.timedOutAttemptIsNotOverlapped` | **A contract stated in prose and not enforced.** The `Job` javadoc says work "should respond to interruption"; nothing made any job do so, and the test's job happened to comply. Same family as defect 11 |
| 20 | 2026-12-10 | 5 | `scheduling.JobScheduler.fail` | Reviewer agent | A failed attempt moves `RUNNING` to `FAILED`, then `FAILED` to `PENDING`, in two separate writes. `FAILED` is not in the `job_run_one_active` index, and `trigger()` is not synchronised with `tick()`. A trigger arriving between the two writes inserts a new `PENDING` row, and the second write then violates the index. The original row stays `FAILED`, which is neither terminal nor recovered by `recoverOrphans`. A crash between the two writes leaves the same stuck row | major | Both moves now commit in one transaction (`JobStore.updateTwice`), the author's choice over widening the index, which would have left the crash case open. Test: `JobSchedulerTest.triggerDuringFailureIsSkipped`, which reproduced the `DuplicateKeyException` before the fix | **The check-then-act race of defect 2, reintroduced.** The index was trusted to make concurrent triggers safe, but a transition passes through a state the index does not cover |
| 21 | 2026-12-10 | 5 | `explanation.ExplanationValidator`, `ExplanationParser`, `docs/design/explanation-validator.md` section 3 | Reviewer agent | A fabricated count can pass the validator. The parser accepts an empty `claims` list. Rule 3 checks only digit strings, so "three pairs of trousers" passes with no claim at all. Nothing ties a number in the text to the claim it belongs to, so a true count stated against the wrong attribute passes rules 2 and 3. This contradicts design section 4: "a number can only reach the user if it came from the database". The fabricated-count test covers only the digit case | critical | Redesigned by the author's decisions (explanation design section 12): the model writes placeholders, and the server fills in every count and value after validation. The claims array is gone, rule 3 forbids digits and quantity words including vague amounts, and a new rule 8 binds each count to its value by sentence. The template uses the same placeholders and passes through the same validator. Section 12.4 states what is still not caught. Tests: `ExplanationValidatorTest.countInWords`, `vagueAmount`, `countWithoutItsValue`, and others | **My own specification error**, as in defect 15. The seven rules were designed against the digit case, and the tests were written from the rules, so they could not find what the rules did not cover |
| 22 | 2026-12-10 | 4, 5 | `orchestration.RecommendationOrchestrator.retrieve`; CLAUDE.md section 1; `docs/design/orchestrator.md`; `docs/measurements.md` | Reviewer agent | `source.retrieve` is called with no try/catch and no timeout, so an exception in one source fails the whole request instead of degrading (CLAUDE.md section 7). CLAUDE.md section 1 says the timeout and partial-failure paths are "specified, implemented and tested", and orchestrator.md says the same. `docs/measurements.md`, written in this increment, repeats it. CLAUDE.md section 4 requires tests for per-source timeout and single-source failure, and none exist | major | Built as orchestrator design section 5 specifies, by the author's choice. Sources run concurrently on virtual threads, each limited to 140 ms within a 150 ms budget: ten times the slowest source's measured maximum. A source that throws or times out is logged, listed in `sourcesFailed`, and left out of fusion, with the reason `SOURCE_FAILED`. Tests: `RecommendationOrchestratorTest.singleSourceFailure`, `perSourceTimeout`, `totalFailure`, `sourcesRunConcurrently`. The latency figures in `docs/measurements.md` predate the change and are marked as owing a rerun | **A document repeated without checking it against the code.** The claim was written when the FastAPI boundary was dropped, and every later document copied it. Same root cause as defect 12: a document and the code describing different systems |
| 23 | 2026-12-10 | 5 | `orchestration.RecommendationResponse`, `explanation.ExplanationsResponse`, `explanation.ExplanationResponse` | Reviewer agent | Internal types are serialised straight to HTTP. `RecommendationResponse` publishes `policy.PolicyApplication`, `policy.PostRankingEvaluation.CapOverride` and `explanation.ExplanationRequests.Status`, and the explanation responses publish `ExplanationRequests.Status` and `Explanation.Source`. This breaks CLAUDE.md section 2b, which was written after the `ImportSummary` case: renaming a field inside the evaluator silently changes the API | major | Open | **A rule followed for the case that prompted it and not generalised.** Section 2b was applied to `ImportSummary` and not checked against the other responses |
| 24 | 2026-12-10 | 5 | `src/main/resources/application.properties` | Reviewer agent | `75c519b` removed `app.demo.customer-email=${DEMO_EMAIL:}` and `app.demo.customer-password=${DEMO_PASSWORD:}`. The keys still bind through relaxed binding as `APP_DEMO_CUSTOMER_*`, so anyone using `DEMO_EMAIL` silently gets no demonstration account. `.env.example` mentions neither name, and the commit message does not record the change | minor | The author chose to restore `DEMO_EMAIL` and `DEMO_PASSWORD`, which matches the naming of every other variable; both are now in `.env.example` and the README. `ConfigurationCompletenessTest.documentedVariablesAreRead` now fails for any variable `.env.example` documents that the configuration does not read | Configuration changed as a side effect of another fix and not recorded. Same family as defects 13 and 14: a setting that appears to take effect and does not |
| 25 | 2026-12-10 | 5 | `scheduling.JobDefinitionRequest`, `scheduling.RetryPolicy` | Reviewer agent | `maxAttempts` and `backoffSeconds` have no upper bound, and the backoff is computed as `backoffSeconds << (attempt - 1)`. Past about 60 attempts the shift overflows `long`, the backoff goes negative and the retry runs immediately | minor | Bounded by the author's choice: at most 10 attempts and 3,600 s of backoff, enforced on the request (`@Max`, a 400), in `RetryPolicy`'s constructor, and by a `CHECK` in migration V7. The longest wait is then 3,600 x 2^8 s. Tests: `RetryPolicyTest.settingsPastTheLimitsAreRefused`, `largestSettingsDoNotOverflow`; `JobAdminApiTest.retrySettingsAreBounded`, `databaseBoundsRetrySettings` | **What counts as valid input was never decided.** `@Min` was added and `@Max` was not asked about |

## Column notes

- **How found** — test-first, reviewer agent, adversarial-tester agent, manual
  review, runtime, build failure. Keep the vocabulary fixed so the column can
  be counted.
- **Severity** — `critical` (security, data loss, wrong recommendations),
  `major` (feature broken), `minor` (cosmetic, logging, naming).
- **Root cause** — why the AI produced it: ambiguous instruction, missing
  constraint in `CLAUDE.md`, hallucinated API, outdated library knowledge,
  misread specification, my own specification error. This column is what makes
  the report interesting rather than a list of bugs.

## Running observation

Two of the first six entries share one root cause: **assumptions that were
correct for Spring Boot 3 and are wrong for Boot 4.2** (defects 1 and 4). A
third, entry 3, was an over-correction in the same direction — avoiding a
library that in fact works. Boot 4 moved to
Jakarta EE 11 and Jackson 3, renamed the web starter, split the test starter,
and dropped some managed dependency versions. Most training data predates it.

Mitigation adopted after defect 1: check a library's current version and
coordinates against the registry before declaring the dependency, rather than
assuming the framework parent manages it. Defects 1 and 3 would each have been
avoided by one lookup.

Extended after defect 4: the same applies to *package* locations, not just
versions. Boot 4 gives every module a dedicated `org.springframework.boot.<module>`
package, so any Boot annotation whose import came from memory needs checking
against the 4.x reference rather than a 3.x example.

Extended after defects 5 and 6: read the existing test classes before adding
one. Both were caused by generating a test in isolation rather than against
the conventions already in the codebase — the opposite failure to 1 and 4, and
not fixable by a registry lookup.

Defect 7 is the most instructive so far: it was introduced *by the fix* for 5
and 6. The per-class container lifecycle and Spring's cross-class context
cache are each individually correct, and only their interaction is wrong. A
fix that passes the test that motivated it is not evidence that it is right —
7 only appeared when the whole suite ran, because the single class under test
had nothing to share a stale context with.

Defect 8 adds a fourth kind: **silent divergence from a written
specification.** The type system catches a field added without resolution, but
nothing caught a field specified and never added. The mitigation adopted is a
test that asserts the registry's size against the number the specification
states, so the two cannot drift apart unnoticed again. It is also the one
defect so far that could not be fixed test-first: a test naming
`ConditionField.CONTEXT_SEASON` does not compile until the constant exists, so
the production change had to come first. That is a real limit of test-first on
type-level changes, not a lapse in discipline.

Defect 9 is a fifth kind, and the first one found by **reading the output of a
passing test run**. Every earlier entry was found by a failure, a review, or a
comparison against the specification; this one was sitting in nine green lines
of startup log that nobody had reason to read. It is also the first entry whose
cause is neither the AI's reasoning nor my instructions to it, but a framework
default that was never chosen by anybody. The verification lesson is narrow and
useful: a passing suite is not a silent suite, and the log of a passing run is
itself evidence worth reading.

Entry 3 is kept in the table although it was withdrawn. An assumption that
proved unnecessarily cautious is as much a finding about AI-assisted
development as one that proved wrong, and deleting it would make the log look
tidier than the work actually was.

Defect 10 adds a fifth root cause and the first that is purely about
*timing*. Every earlier entry was a wrong fact — a package that had moved, a
field that was missing, a version that was unmanaged. This one was a correct
fact with the wrong model of when it takes effect, and the symptom actively
misled: a foreign key violation naming a row that the code had just created.
The mitigation does not generalise to "always flush"; it is narrower and more
useful: where raw SQL and an object mapper write inside one transaction, the
raw SQL sees only what has been flushed, so the ordering has to be made
explicit at the boundary where they meet.

## Observations that are not defects

Recorded because the report's verification section needs them and they would
otherwise be lost.

**The `jsonb` column type validates JSON syntax before any Java code runs.**
Writing `PolicyPersistenceIntegrationTest` surfaced this: a row with malformed
JSON cannot be inserted into a `jsonb` column at all — PostgreSQL rejects it.
So `PolicyDefinitionCodec`'s `definition.malformed` path is unreachable from
the database and matters only for definitions arriving through the
administration API. The column type is doing validation work that had been
assumed to be the codec's. The codec keeps the check, because the API is a real
source of malformed input, but the division of labour is now understood rather
than assumed. Worth noting for the report: this is a case where a *schema*
decision removed a class of failure from application code, which is the
opposite of the usual direction.

**Mockito self-attaches as a Java agent under JDK 25.** Every test run warns
that dynamic agent loading will be disallowed in a future JDK release. Harmless
now and not worth the remaining time, but it is a known future breakage of the
build rather than an unknown one, which is the distinction worth recording.

## What to do with this at the end

Count by **how found** and by **root cause**. Those two counts answer the
brief's question directly: which verification methods actually caught things,
and which failures were the AI's versus failures of the instructions given to
it. If a root cause recurs, the fix belongs in `CLAUDE.md` — and that edit
shows up in its git history, which is the prompt-refinement record.
