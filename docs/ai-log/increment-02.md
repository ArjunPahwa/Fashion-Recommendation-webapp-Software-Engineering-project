# Increment 2 — authentication and authorization

**Dates:** 2026-12-04
**Tag:** `iteration-02`

Goal: a customer can create an account and sign in, and the two roles are
separated in both directions. First increment with user-facing behaviour.

---

## 1. Stories

| ID | Story | Priority | Est | Actual | Status |
|---|---|---|---:|---:|---|
| S-02 | Register an account | Must | 0.5 | 0.5 | Done |
| S-03 | Sign in and receive a token | Must | 1.0 | 0.5 | Done |
| S-04 | Role separation enforced in both directions | Must | 0.5 | 0.25 | Done |

**Suite at close: 28 tests, 0 failures, 0 errors, 8.8 seconds.**

### Changes to the plan during the increment

| Change | Reason |
|---|---|
| `/api/me` and `/api/admin/ping` added | Not in the backlog. Role separation cannot be tested without one endpoint on each side of the boundary. `AdminPingController` is explicitly temporary and is replaced by the policy administration API |
| Admin seeding added | Not in the backlog. Registration only ever creates `CUSTOMER` accounts, so without a seeder there is no route to an `ADMIN` and S-04 is untestable |
| Four tests deleted | `AuthenticationFlowTest` initially duplicated four registration cases already covered by `CustomerRegistrationIntegrationTest`, which also asserts database state. The weaker duplicates were removed |

---

## 2. Design decided before implementation

Registration (S-02) was implemented by hand first, then reviewed. Login (S-03)
was specified before generation: the token's subject, the single failure mode,
the constant-work requirement, and the authority prefix were all decided in
advance and given as constraints.

### Security decisions, each one tested

**Identical responses for unknown email and wrong password.** One
`InvalidCredentialsException`, one message, an empty details map, the same 401.
The test asserts both bodies carry the same error code and message, so the
response cannot be used to enumerate accounts.

**Constant work on both login paths.** When the email is not found,
`AuthenticationService` still runs `passwordEncoder.matches` against a fixed
dummy BCrypt hash. Without it, the unknown-email path returns in microseconds
while the wrong-password path spends roughly 100 ms in BCrypt — a difference
measurable over a network and sufficient to enumerate accounts. The response
bodies being identical is worth nothing if the timing is not.

**Role is never bound from a request.** `Customer.register` hard-codes
`CUSTOMER`. The only route to `ADMIN` is `CustomerAdminFactory`, reachable only
from the seeder. A test posts `"role":"ADMIN"` to the registration endpoint and
asserts the created account is a `CUSTOMER`.

**Token subject is the customer id, not the email.** Emails change; ids do not.

**Authorities are prefixed `ROLE_`.** Spring's `hasRole("ADMIN")` looks for the
authority `ROLE_ADMIN`. Without the prefix every `hasRole` check fails silently
while `hasAuthority` checks pass — an admin would be refused their own
endpoints with no error anywhere.

**401 rather than 403 for missing credentials.** An `HttpStatusEntryPoint`
makes an unauthenticated request to a protected path return 401; 403 means
credentials were understood and refused.

**Signing key validated at startup.** HS256 needs at least 256 bits.
`JwtService` refuses a shorter secret in its constructor, so a weak key is a
startup failure rather than a silent weakness. `app.jwt.secret` has no default.

**Admin credentials come from the environment, seeded idempotently.** Not a
migration — a migration would mean committing a password hash. The seeder does
nothing once any admin exists, so a restart cannot resurrect a deleted admin
or overwrite a changed password.

---

## 3. AI tooling

| Tool | Used for |
|---|---|
| Claude (web, then Claude Code CLI) | Review of hand-written registration code; generation of the JWT and authentication layer from a written specification; test authoring; diagnosis of the test-harness failures below |

Registration was written by hand and reviewed by the assistant; the review
found defect 2. Login was generated from a specification and introduced
defects 4 through 7. Both routes produced defects, of different kinds.

---

## 4. Verification

### Tests written

| Test class | Cases | Covers |
|---|---:|---|
| `JwtServiceTest` | 6 | Round trip, token signed with another key refused, tampered token refused, expired token refused, malformed token refused, short secret refused at construction. No Spring context or database |
| `CustomerRegistrationIntegrationTest` | 5 | Stored hash matches the BCrypt pattern and is not the plaintext, role injection refused, short password, over-long password in UTF-8 bytes, duplicate email without creating a second row |
| `AuthenticationFlowTest` | 9 | Login, case-insensitive login, indistinguishable failure modes, absent token, garbage token, valid token, customer refused an admin endpoint, admin allowed, admin allowed a customer endpoint |

### Test suite performance

Collapsing four per-class Testcontainers setups into one shared base class
took the suite from **4 minutes 44 seconds to 8.8 seconds**. The application
context is built once (2.05 s) and reused; later classes start in 0.008 to
0.164 s. One PostgreSQL container runs instead of four.

Worth recording because it changes how the remaining increments can be worked:
a suite that runs in under ten seconds can be run on every change, which is
what makes test-first practical on a constrained time budget.

### Defects found

Five, recorded in `docs/defect-log.md`.

2. **Duplicate-email race returning 500.** Found by review of hand-written
   code. `existsByEmailIgnoreCase` followed by `save` is a read-then-write; two
   concurrent registrations of one email both pass the check, and the loser
   hits the unique index with an unhandled `DataIntegrityViolationException`.
   Fixed by catching it and rethrowing as `DuplicateEmailException`, and by
   using `saveAndFlush` so the constraint fails inside the try block rather
   than at commit. Severity major.

4. **`@AutoConfigureMockMvc` imported from the Boot 3 package.** Compile error.
   Boot 4 moved the slice annotations into per-technology test modules. Also
   relevant: Boot 4 no longer configures MockMvc from `@SpringBootTest` alone,
   so the annotation is required. Severity major.

5. **`AuthenticationFlowTest` had no datasource.** Context failed to load with
   "Failed to determine a suitable driver class". The three existing test
   classes each declared their own container; the new test neither followed
   that pattern nor replaced it. Severity major.

6. **Three containers and four application contexts for one suite.** Found
   while fixing 5. One class used `RANDOM_PORT` while the others used the
   default web environment, which alone forks Spring's context cache. Severity
   minor.

7. **The fix for 5 and 6 introduced a worse failure.** The shared container
   used `@Testcontainers` and `@Container` — a per-class lifecycle — while
   Spring's context cache spans classes. The cached datasource kept pointing at
   a container that had already been stopped, so every class after the first
   failed after 30-second connection timeouts. Replaced with the
   singleton-container pattern: a static field started in a static initialiser,
   no lifecycle annotations, cleaned up by Ryuk at JVM exit. Severity major.

### What the defects say

Three distinct root causes, each needing a different mitigation:

| Kind | Entries | Mitigation |
|---|---|---|
| Stale framework knowledge | 4 (and 1, 3 in increment 1) | Check the registry for versions and the 4.x reference for package locations |
| Insufficient context — generated without reading existing conventions | 5, 6 | Read the existing classes before adding one. Not fixable by a lookup |
| Interaction between two individually correct mechanisms | 7 | Run the whole suite, not just the test that motivated the change |

Defect 7 is the most instructive of the project so far. It **passed when its
own test class was run in isolation**, because a single class has no later
class to inherit a stale context from. A fix that passes the test which
motivated it is not evidence that the fix is correct. That is a finding about
verifying AI-generated code, not about Spring.

Notice also that the hand-written path and the generated path failed
differently. The hand-written code had a concurrency defect a reviewer caught
by reasoning about it. The generated code had integration defects that only
running everything caught. Review and execution are not substitutes.

---

## 5. Retrospective

Login took half its estimate because the specification was written first; the
assistant had a target rather than a blank page.

The time did not go into the feature. It went into the test harness — four of
the five defects were infrastructure, and defect 7 cost roughly ten minutes of
wall-clock waiting on 30-second connection timeouts. The feature code was
essentially right first time; the scaffolding around it was not.

What to do differently, in order of value:

1. Run the **whole** suite after any change to shared test infrastructure.
2. Read the existing test classes before writing a new one.
3. Verify package locations against the 4.x reference before writing an import.

---

## 6. Exit criteria

| Criterion | Status |
|---|---|
| Customer can register with a validated, hashed password | Met |
| Customer can sign in and receive a bearer token | Met |
| Unknown email and wrong password are indistinguishable in body and in timing | Met |
| Registration cannot create an administrator | Met |
| Customer refused admin endpoints; admin allowed both | Met |
| Invalid, tampered and expired tokens refused | Met |
| Full suite passes | Met — 28 tests, 0 failures, 8.8 s |
| Tagged `iteration-02` | Pending |
