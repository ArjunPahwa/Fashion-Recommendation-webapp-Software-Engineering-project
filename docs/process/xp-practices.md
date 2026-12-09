# Software Development Process — XP, as actually applied

Status: process definition. Written before implementation begins.

This document states which Extreme Programming practices this project adopts,
which it adapts, which it does not adopt, and why. It is written before any
code so that the claim "this project used XP" can be checked against it rather
than asserted.

---

## 1. Why XP rather than Scrum

Scrum is defined by its roles: a Product Owner who owns the backlog, a Scrum
Master who serves and protects the team, and a self-organising cross-functional
team of six plus or minus three that commits as a group. The ceremonies that
give Scrum its substance — sprint planning negotiation, the daily stand-up,
the review with stakeholders, the retrospective — all presuppose several
people.

This is a single-developer project. Playing all three roles would make the
ceremonies theatre.

XP is defined by *practices* rather than roles. Each practice either shows up in
the repository or it does not, which makes the claim verifiable: test-first
development is visible in commit order, continuous integration in the CI run
history, small releases in the tags, refactoring in the diffs.

Kanban was also considered and rejected: it would be defensible solo, but it
produces far fewer artifacts, and the project brief explicitly asks for
backlogs and burndown charts.

---

## 2. Practices adopted

| Practice | How it is applied | Evidence produced |
|---|---|---|
| Comprehensive automated testing | Every story carries tests that run in CI. 28 tests after increment 2, suite time 8.8 s | Test files; CI history |
| Test-first development | **Adopted from increment 3.** No production code without a failing test first; the test tables in `docs/design/*.md` are the specification those tests implement. Increments 1 and 2 were test-after — see §4a | Failing-test commits from increment 3 onward |
| Incremental planning | A prioritised product backlog; only the next iteration planned in detail; re-prioritised at each iteration boundary | `product-backlog.md`; per-iteration logs |
| Small releases | One tagged increment per iteration, each delivering working tested software | Git tags |
| Continuous integration | GitHub Actions on every push; a red build is fixed before new work | CI run history |
| Refactoring | Continuous, with named refactorings recorded when structural | Diffs; iteration logs |
| Simple design | One backend, one ML service, no Kafka, Redis, or multiple instances. `CLAUDE.md` §8 lists what is deliberately excluded | `CLAUDE.md` |
| Sustainable pace | No crunch; velocity tracked per iteration rather than hours worked | Velocity table |
| Coding standards | Stated in `CLAUDE.md` §2 and enforced in review and CI | `CLAUDE.md`; linter config |

---

## 3. Practices adapted

### On-site customer

XP wants a customer embedded full-time, writing acceptance tests as development
proceeds. The customer here is the course supervisor, reachable
asynchronously. One real feedback cycle has already occurred: the initial
proposal was revised after feedback that it under-emphasised customizability
and programmability, which is what produced the policy engine as the project's
central contribution.

Adaptation: customer feedback is sought at iteration boundaries rather than
continuously, and recorded. Acceptance criteria are written by the developer
from the approved proposal rather than by the customer.

### Planning game

XP splits planning between customer and team: the customer knows business
value, the team knows cost. Here one person holds both. The split is preserved
artificially by deriving business value from the approved proposal and the
assessment criteria, rather than from developer preference — a story is
high-priority because the proposal commits to it, not because it is
interesting to build.

---

## 4a. Test-first development: adopted late, and why that is recorded

Test-first development is listed above as adopted **from increment 3 onward**.
In increments 1 and 2 it was not followed: the schema, the JWT layer and the
authentication service were written first and their tests written afterwards,
and both landed in the same commit. There is therefore no failing-test commit
for those two increments, and the practice cannot be claimed for them.

This is recorded rather than quietly asserted because the practice's evidence
is the commit order, which anyone can inspect. A claim the repository
contradicts would undermine the rest of this document.

It also had a measurable consequence. Defects 5 and 6 in
`../defect-log.md` were both caused by writing a test to match code that
already existed rather than against the written specification: the new test
followed neither the container convention already present in the codebase nor
replaced it, and nothing ran until every file existed. Writing the test first
would have surfaced the missing datasource immediately, on an empty
implementation.

### Why the ordering is the practice, and not ceremony

Four reasons, each evidenced by something that happened in this project rather
than quoted from a textbook.

**A test written after the code tests the code, not the specification.**
Defects 5 and 6 in `../defect-log.md` are exactly this failure. The
authentication tests were written once the authentication layer existed, so
they were written to match what had been built: they followed neither the
Testcontainers convention already present in the codebase nor replaced it, and
nothing ran until every file compiled. Written first, the missing datasource
would have surfaced against an empty implementation in seconds.

**A test that has never failed might be asserting nothing.** Of the 34
validation tests, four assert that a policy *is* valid —
`wellFormedPolicyIsValid`, `boostOfExactlyOneIsAccepted`,
`existsWithoutValueIsAccepted`, `inWithValidListIsAccepted`. Had the validator
been written first with a defect that returned "valid" for every input, all
four would have passed, and they would have given false confidence in a
validator that validated nothing. Watching them fail against
`UnsupportedOperationException` proves they are genuinely wired to the code
under test. Seeing a test fail is the only way to know it can.

**It forces the interface to be designed from the caller's side.** Writing the
validation tests before the validator is what produced `ValidationResult` with
stable violation codes rather than human-readable messages, a `path` on every
violation, and the rule that all violations are reported rather than the first.
Implementation-first would very likely have thrown an exception on the first
problem — quicker to write, worse to use, and the administration screen would
have been reduced to fixing one error per submission.

**The commit pair is the evidence.** The claim in the table above rests on
there being, for each story, a commit containing a failing test followed by a
commit containing the implementation. That ordering is inspectable by anyone
with the repository. It is also why increment branches must not be
squash-merged (`../../CLAUDE.md` section 9a): squashing would collapse the pair
and destroy the evidence.

### Where the practice does not reach

Defect 8 could not be fixed test-first. The field registry was missing two
fields that the specification requires, and a test naming
`ConditionField.CONTEXT_SEASON` does not compile until that constant exists —
so the production change had to come first, and the test could only be a
regression test afterwards.

This is a limit of the practice on type-level changes rather than a lapse in
discipline, and it is recorded as such in the defect log. Test-first works on
behaviour; it cannot test a name into existence.

From increment 3 the loop is: take a row from the specification's test table,
write the test, run it, see it fail, commit the failing test, implement, run,
commit. The policy engine is the right place to start doing this properly —
it is plain Java with no framework involvement, and `../design/policy-engine.md`
already specifies 27 test cases, so the tests are derived from the
specification rather than from the implementation.

What stays true for increments 1 and 2: the tests exist, they are
specification-derived in content, they run in CI, and the schema constraints
were independently probed against a real PostgreSQL instance before the test
was written. That is comprehensive automated testing, which is a genuine XP
testing feature. It is not test-first, and the two are not interchangeable.

## 4. Practices NOT adopted

### Pair programming

Not adopted. It is a social practice whose value lies in knowledge sharing
across a team, collective ownership, and continuous peer review. None is
achievable in a single-developer project.

**An AI coding assistant is not a substitute.** XP's pairs rotate so that
knowledge spreads and the project's risk falls when a team member leaves; an
assistant rotates through no team and shares knowledge with no colleague. It
bears no responsibility for the code. The first value of the Agile Manifesto is
individuals and interactions *over* processes and tools, and an assistant is on
the tools side of that sentence.

The review function pair programming provides is instead covered by:

- test-first development, where the test is written by the developer before the
  assistant produces an implementation
- mandatory self-review of all generated code before commit
- an independent fresh-context review agent run on each increment's diff, which
  has not seen the conversation that produced the code
- static analysis and continuous integration as an automated second look

### Collective code ownership

Not applicable. Team of one.

---

## 5. The deviation that needs stating plainly

**This project performs substantial up-front design, which orthodox XP does
not.** Four subsystem specifications — policy engine, orchestrator, scheduler,
explanation validator — were written in full before implementation began. XP's
simple design practice would instead let the design emerge through refactoring.

This is deliberate, and it is driven by the assessment rather than by
engineering preference. The project brief requires that:

- the architecture is owned by the student even where an agent writes the code
- UML diagrams reflect a design the student instructed the AI to build
- complex custom logic is documented algorithmically before it is generated
- the student can fully explain the generated logic

Those requirements are incompatible with letting the design of the policy
engine emerge from the code. Writing the specification first is also the
mechanism by which the AI is constrained: the specification is the input the
assistant is given, which is what makes the architecture the student's.

The deviation is bounded, not total:

- the specifications define behaviour and invariants, not implementation
- each specification's test table is the set of failing tests to write first,
  so from increment 3 the failing test for each story is already written down
  before implementation begins (see §4a for increments 1 and 2)
- specifications are revised when implementation reveals them to be wrong, and
  those revisions are recorded as evidence of iteration rather than hidden
- no code was written before its iteration

Honest summary for the report: **plan-driven design, agile delivery.** The
process is XP in its delivery practices and plan-driven in its design phase,
and the reason is the assessment's architectural-ownership requirement. Claiming
orthodox XP would be false.

---

## 6. Iteration mechanics

- **Length**: increments of one to three days rather than the one to two
  weeks XP suggests. The compression is a consequence of the capacity
  available to a single developer, not a disagreement with the practice; the
  ordering and the artifacts per increment are unchanged.
- **Planning**: at each iteration start, re-prioritise the backlog, select
  stories up to the available velocity, break them into tasks.
- **Estimation**: ideal days, half-day granularity. The first iteration's
  velocity is a guess; subsequent iterations use the previous iteration's
  actual completed points — XP's "yesterday's weather". Estimates are never
  revised retrospectively to match what happened.
- **Closing**: tag the increment, write the iteration log while the detail is
  fresh, record velocity, run the review agent, and hold a written
  retrospective.
- **Re-prioritisation is expected.** Stories dropped, split, or deferred are
  recorded with the reason. A backlog that never changes is evidence the
  process was not agile.

---

## 7. Artifacts produced per iteration

| Artifact | Location |
|---|---|
| Story cards with estimates and actuals | `product-backlog.md`, iteration section |
| Task breakdown | Iteration log |
| Velocity | `velocity.md` |
| Burndown | Iteration log, from task completion dates |
| Review agent findings | Iteration log |
| Defects found in generated code | `../defect-log.md` |
| AI tooling, prompts, refinement | `../ai-log/increment-NN.md` |
| Retrospective | Iteration log |
| Tag | `git tag iteration-NN` |
