# Increment 1 — foundation: it runs

**Dates:** 2026-12-04 to 2026-12-05
**Tag:** `iteration-01`

Goal: a thin vertical slice through every layer — database, migrations,
authentication, authorization — with no recommendation logic. Chosen so that
integration problems surface on day one rather than in the final days.

---

## 1. Stories

| ID | Story | Priority | Est | Actual | Status |
|---|---|---|---:|---:|---|
| S-01 | Versioned schema, reproducible from an empty database | Must | 1.0 | 0.5 | Done |
| S-02 | Register an account | Must | 0.5 | 0.5 | Done |
| S-03 | Sign in and receive a token | Must | 1.0 | 0.5 | Done |
| S-04 | Role separation enforced in both directions | Must | 0.5 | 0.25 | Done |
| S-05 | Browse a paginated product catalogue | Must | 1.0 | — | Deferred to increment 2 |
| S-06 | CI runs the suite on every push | Must | 0.5 | 0.25 | Workflow written, first run pending |

Committed 4.5 ideal days; completed 2.0 against stories closed.

**Suite status at close: 28 tests, 0 failures, 0 errors.**

### Changes to the plan during the increment

| Change | Reason |
|---|---|
| S-05 deferred to increment 2 | The code deadline was confirmed as one week on day one. The delivery plan was rewritten, and the catalogue moved to sit next to the dataset import, which it depends on |
| Testcontainers dropped from the test strategy | See the defect below. The project is at Testcontainers 2.0.5, a major version whose API could not be verified cheaply. The migration tests run against a real PostgreSQL database instead, and CI uses a service container. The guarantee is unchanged |
| `/api/me` and `/api/admin/ping` added | Not in the backlog. Role separation (S-04) cannot be tested without one endpoint on each side of the boundary. `AdminPingController` is explicitly temporary and is replaced by the policy administration API in increment 2 |

---

## 2. Design decided before implementation

Written before any code in this increment:

- `docs/design/policy-engine.md` — rule schema, three evaluation scopes,
  two-pass evaluation, ten conflict rules, 27 test cases
- `docs/design/orchestrator.md` — rank fusion, provenance, time budgets, 22
  test cases
- `docs/design/scheduler.md` — state machine, dependency rule, 26 test cases
- `docs/design/explanation-validator.md` — structured-output validation, 26
  test cases
- `docs/process/xp-practices.md`, `product-backlog.md`, `delivery-plan.md`

The schema in `V1__initial_schema.sql` is a reconciliation of the DDL
fragments from those four specifications, minus the scheduler tables, which
are omitted because the scheduler is specified but not implemented this cycle.

Two decisions were made by writing the specifications together rather than
separately, and would not have been caught otherwise:

- RRF fused scores are around 0.016 at rank 1, while policy boosts are around
  0.20. Without rescaling the fused score to [0,1] before policy evaluation,
  any soft policy would completely dominate retrieval. This is recorded in
  `orchestrator.md` §3.4
- `ADJUSTMENT_CAP` only has an interpretable meaning after that rescaling, so
  it is left as an open configuration value rather than a constant

---

## 3. AI tooling

| Tool | Used for |
|---|---|
| Claude (web, then Claude Code CLI) | Design specification drafting, schema reconciliation, implementation of the JWT and authentication layer, test authoring, review of hand-written registration code |
| Claude Code `reviewer` agent | Defined in `.claude/agents/reviewer.md`; not yet run on a diff |
| Claude Code `adversarial-tester` agent | Defined; scheduled for the policy engine in increment 2 |

Registration (S-02) was implemented by hand and then reviewed by the
assistant. The authentication layer (S-03) was generated from a specification
written first. Both routes produced defects; see below.

---

## 4. Constraints given

`CLAUDE.md` was committed before any code and revised once during the
increment. Its git history is the record of refinement:

| Commit | Change |
|---|---|
| initial | Service boundaries, package structure, policy engine invariants, test-first rule, security rules, out-of-scope list, open decisions |
| settle | Open decisions resolved: 2,000 customers, plain ViT-B/16, retrieval behind an interface, stored profiles, Flyway, Java 21. Added §3a with the retrieval and profile rules |

The constraint that did the most work was §1, the service boundary rule. It
removed an entire class of suggestion — putting decision logic in the Python
service — without needing to argue about it each time.

---

## 5. Verification

### Tests written

| Test class | Cases | Covers |
|---|---:|---|
| `SchemaMigrationTest` | 7 | S-01: migration completeness, Flyway history, case-insensitive email uniqueness, 768-dimension profile constraint, role constraint, policy default-disabled, policy scope constraint |
| `JwtServiceTest` | 6 | S-03: round trip, foreign key rejected, tampered token rejected, expired token rejected, malformed token rejected, short secret refused at construction |
| `AuthenticationFlowTest` | 9 | S-03, S-04: login, case-insensitive login, indistinguishable failure modes, absent token, garbage token, valid token, customer refused admin endpoint, admin allowed, admin allowed customer endpoint |
| `CustomerRegistrationIntegrationTest` | 5 | S-02: hashed password stored and matching the BCrypt pattern, role injection refused, short password, over-long password in UTF-8 bytes, duplicate email without creating a second row |
| `SoftwareProjectApplicationTests` | 1 | Context loads |

Four registration tests were removed from `AuthenticationFlowTest` as
duplicates: `CustomerRegistrationIntegrationTest` already covered the same
cases and asserted database state as well as the response, which is the
stronger test.

### Independent verification of the schema

Before the migration was committed, it was applied to an empty PostgreSQL 16
instance and each constraint was probed with deliberately invalid inserts: a
two-element profile vector, a role of `WIZARD`, an interaction kind of
`SNIFF`, a policy scope of `SOMEWHERE`, and a duplicate email differing only
in case. All five were refused, and two valid inserts were accepted. The DDL
was not trusted on inspection alone.

### Test suite performance

Collapsing four per-class Testcontainers setups into one shared base class
took the suite from **4 minutes 44 seconds to 8.8 seconds**. The application
context is built once (2.05 s) and reused; subsequent test classes start in
0.008 to 0.164 s. One PostgreSQL container runs instead of four.

This is worth recording because it changes how the remaining increments can
be worked: a suite that runs in under ten seconds can be run on every change,
which is what makes test-first practical on a constrained time budget.

### Defects found

Seven, all recorded in `docs/defect-log.md`. Three groups:

1. **Testcontainers dependencies declared with no version.** Build failed
   immediately. Root cause: outdated library knowledge — Spring Boot 3's parent
   manages Testcontainers versions, Boot 4.2's does not. Severity major;
   resolved by removing the dependency.

2. **Duplicate-email race returning 500.** Found by review of hand-written
   code. `existsByEmailIgnoreCase` followed by `save` is a read-then-write;
   two concurrent registrations of one email both pass the check and the loser
   hits the unique index, throwing `DataIntegrityViolationException`, which
   nothing handled. Severity major. Fixed by catching it and rethrowing as
   `DuplicateEmailException`, and by using `saveAndFlush` so the constraint
   fails inside the try block rather than at commit.

3. **AssertJ assumed available in test scope.** Boot 4 split
   `spring-boot-starter-test` into per-area starters and AssertJ's presence
   could not be confirmed. Severity minor; avoided by using JUnit 5 assertions
   throughout.

4. **`@AutoConfigureMockMvc` imported from the Boot 3 package.** Compile
   error. Boot 4 moved the slice annotations into per-technology test modules;
   the correct package is `org.springframework.boot.webmvc.test.autoconfigure`.
   Severity major.

5. **`AuthenticationFlowTest` had no datasource.** Context failed to load with
   "Failed to determine a suitable driver class". The three pre-existing test
   classes each declared their own container; the new test followed neither
   that pattern nor replaced it. Severity major.

6. **Three containers and four application contexts for one suite.** Found
   while fixing 5. Severity minor.

7. **The fix for 5 and 6 introduced a worse failure.** The shared container
   used `@Testcontainers` and `@Container`, which is a per-class lifecycle,
   while Spring's context cache spans classes — so the cached datasource kept
   pointing at a container that had already been stopped, and every class after
   the first failed after 30-second connection timeouts. Replaced with the
   singleton-container pattern. Severity major.

Grouping the root causes:

- **Stale framework knowledge** (1, 4, and the withdrawn 3): assumptions valid
  for Spring Boot 3 and invalid for 4.2. Mitigated by checking the registry
  for versions and the 4.x reference for package locations.
- **Insufficient context** (5, 6): code generated without reading the
  conventions already present in the codebase. Not fixable by a lookup.
- **Interaction between two correct mechanisms** (7): the per-class container
  lifecycle and the cross-class context cache are each right alone.

Defect 7 is the most instructive. It passed when its own test class was run in
isolation, because a single class has no later class to inherit a stale context.
A fix that passes the test which motivated it is not evidence that the fix is
correct — only running the whole suite exposed it. That is a finding about
verifying AI-generated code rather than about Spring.

Stale framework knowledge remains the dominant risk for the rest of the
project and is recorded as such in `docs/process/delivery-plan.md` §6.

---

## 6. Security decisions worth recording

Three were made deliberately rather than by default, and each is tested:

**Identical responses for unknown email and wrong password.** One
`InvalidCredentialsException`, one message, an empty details map, and the same
401. `AuthenticationFlowTest` asserts the two bodies carry the same error code
and message.

**Constant work on both login paths.** When the email is not found,
`AuthenticationService` still runs `passwordEncoder.matches` against a fixed
dummy hash. Without it the unknown-email path returns in microseconds while
the wrong-password path spends about 100 ms in BCrypt — a timing difference
measurable over a network and sufficient to enumerate accounts.

**Role is never bound from a request.** `Customer.register` hard-codes
`CUSTOMER`; the only path to `ADMIN` is `CustomerAdminFactory`, reachable only
from the seeder. A test posts `"role":"ADMIN"` to the registration endpoint and
asserts the created account is a `CUSTOMER`.

Also: `hasRole("ADMIN")` requires the authority `ROLE_ADMIN`, so the filter
prefixes the role name. Without the prefix every `hasRole` check fails
silently while `hasAuthority` checks pass — a defect that would have shown up
as an admin being refused their own endpoints.

The admin account is seeded from environment variables by an idempotent
`ApplicationRunner`, not by a migration: a migration would mean committing a
password hash.

---

## 7. Retrospective

The up-front specification work paid for itself immediately. The schema took
half a day instead of a day because the tables were already decided, and the
authentication layer was generated from a written specification rather than
improvised.

The cost of that work is a real deviation from XP's simple-design practice,
recorded in `docs/process/xp-practices.md` §5. The honest description of this
project's process is plan-driven design with agile delivery.

The week-long deadline was confirmed on day one, which forced the scope cut in
`delivery-plan.md` before any code was written rather than after. Deciding the
drop order in advance is the single most useful thing done in this increment.

What to do differently, in order of value:

1. Run the **whole** suite after any change to shared test infrastructure.
   Defect 7 was invisible when its own class ran alone.
2. Read the existing test classes before writing a new one. Defects 5 and 6
   were both caused by working in isolation from conventions already present.
3. Verify library versions and package locations against the registry and the
   4.x reference before declaring a dependency or writing an import. Defects 1
   and 4 would each have been avoided by one lookup.

---

## 8. Exit criteria

| Criterion | Status |
|---|---|
| Empty database reaches current schema by migration alone | Met — verified by `SchemaMigrationTest` against a fresh container, and separately by applying the migration to an empty PostgreSQL 16 instance by hand |
| Customer can register and sign in | Met |
| Admin refused customer endpoints and the reverse | Met |
| Full suite passes | Met — 28 tests, 0 failures, 8.8 s |
| CI green on push | Workflow written; first run pending |
| Catalogue browsable | Deferred to increment 2 |
| Tagged `iteration-01` | Pending |
