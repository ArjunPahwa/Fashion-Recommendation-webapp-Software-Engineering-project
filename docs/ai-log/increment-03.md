# Increment 3 — policy engine

**Branch:** `increment/03-policy-engine`
**Dates:** 2026-12-07

The approved contribution, and the first increment worked test-first
throughout. See `../process/xp-practices.md` section 4a for why the practice
starts here rather than at increment 1.

---

## 1. Stories

| ID | Story | Priority | Est | Actual | Status |
|---|---|---|---:|---:|---|
| S-22 | Candidate-scope policies evaluated hard-then-soft so exclusions always win | Must | 2.0 | 0.5 | Done |
| S-23 | Policy evaluation deterministic under shuffled input order | Must | 1.0 | included in S-22 | Done |
| S-21 | Policies validated against a fixed schema so invalid rules cannot be saved | Must | 1.5 | 0.5 | Done |
| S-24 | Administrator can create, edit, enable, disable and prioritise policies | Must | 1.5 | — | Not started |
| S-26 | Every recommendation records which policies affected it | Must | 1.0 | — | Not started |

Suite at the time of writing: **57 tests, 0 failures** — 18 candidate
evaluation, 34 validation, 5 context field.

### Changes to the plan during the increment

| Change | Reason |
|---|---|
| `ConditionField.Namespace` added | The scope rules need to know whether a field describes a candidate. Deriving that from the wire-name prefix would make the validator depend on a naming convention holding |
| Source and cap actions report `then.unsupported` | `ENABLE_SOURCE`, `DISABLE_SOURCE` and `CAP_PER_CATEGORY` are specified but not buildable against an action whose value is a `Double`, and the scopes that use them are cut (`../process/delivery-plan.md` section 3) |
| Validation written as Java rather than a JSON Schema document | See section 4 |

---

## 2. Test-first, and the evidence for it

Each story is two commits: the failing test, then the implementation. For the
validator, 34 tests ran against an `UnsupportedOperationException` before a
line of logic existed; for the evaluator, 18.

Four of the 34 validation tests assert that a policy **is** valid —
`wellFormedPolicyIsValid`, `boostOfExactlyOneIsAccepted`,
`existsWithoutValueIsAccepted`, `inWithValidListIsAccepted`. Had the validator
been written first with a defect that returned "valid" for every input, all
four would have passed, and would have given false confidence in a validator
that validated nothing. Watching them fail proves they are wired to the code
under test. Seeing a test fail is the only way to know that it can.

Writing the tests first also shaped the interface. `ValidationResult` carries
stable violation codes rather than human-readable messages, every violation
carries a path, and all violations are reported rather than the first. An
implementation-first validator would very likely have thrown on the first
problem — quicker to write, and it would have reduced the administration
screen to fixing one error per submission.

The commit pair is the evidence, which is why `../../CLAUDE.md` section 9a
forbids squash-merging an increment branch: squashing would collapse the pair.

---

## 3. Evaluation: implementation decisions

**Hard precedence is structural, not a comparison.** Excluded candidates never
enter the soft pass, so there is no code path on which an adjustment competes
with an exclusion. The test that proves it puts the soft policy at priority 1
and the hard one at 99: if precedence came from evaluation order rather than
from the two-pass structure, the boost would win.

**Two total orders, both load-bearing.** Policies evaluate by
`(priority, id)`; candidates rank by `(finalScore desc, productId asc)`. The
ranking tie-break matters because ties are common once adjustments clamp to
the cap. The evaluation order matters because **floating-point addition is not
associative** — summing the same adjustments in a different sequence can change
the last bit of a score and flip the order of near-ties. The determinism test
shuffles the policy list 100 times and compares with
`Double.doubleToRawLongBits`, not a delta.

**The cap applies to the total, outside the accumulation loop.** Six boosts of
0.2 sum to 1.2 and clamp to 0.5. Clamping per policy would give the same answer
in that case but the wrong one for `+0.4` then `−0.9`, which must net to
`−0.5`.

**The field switch has no `default` branch.** Adding a field to the registry
becomes a compile error in `ConditionEvaluator` until it is resolved. With
`default -> null`, a new field would silently resolve to null, every condition
on it would evaluate false, and the policy would appear to do nothing with no
error anywhere.

**Condition evaluation never throws.** A null, missing or type-incompatible
attribute evaluates false. The H&M product metadata has gaps, so this path runs
in normal operation, and an exception here would fail a customer's
recommendation request over a missing colour label. One consequence surprises
people and is therefore a test: `NEQ` is **false** for a product with no value
for that field, because a difference cannot be asserted from a value that is
absent.

---

## 4. Validation: why code rather than a JSON Schema document

`../design/policy-engine.md` section 3 says policies are "validated against a
fixed JSON Schema". The implementation is a Java validator instead, and the
reason is that **roughly half the rules are cross-field**:

- whether `GT` is legal depends on the declared type of the field named in the
  same condition
- which actions are legal depends on the policy's scope **and** its type
- which fields may be referenced depends on the scope

JSON Schema cannot express any of those. A schema document would have checked
the easy half — required keys, enum membership, array-ness — and left the half
that actually matters unchecked, while appearing to be the authority. The rule
list in `PolicyValidator` is the schema, stated once, in a language that can
enforce all of it.

The specification should be amended to say so. An implementation that quietly
diverges from a written specification is exactly what produced defect 8.

### Two behaviours that matter as much as the rules

**Every violation is reported, not the first.** The three action checks — scope
compatibility, type compatibility, value range — are evaluated independently.
A HARD policy that boosts by −1.0 with a malformed id and an incompatible
operator returns four violations, so an administrator sees every problem in one
pass.

**`enabled` is ignored during validation.** A policy stored broken but disabled
would fail the moment somebody enabled it, which is the worst possible time to
discover it.

---

## 5. AI tooling

| Tool | Used for |
|---|---|
| Claude (web, with the repository connected) | Test authoring from the specification's test tables; implementation against the failing tests; review of the specification against the implementation, which found defect 8 |
| `reviewer` agent | Not yet run on this branch; due before the pull request per `../../CLAUDE.md` section 9a |
| `adversarial-tester` agent | Not yet run; the policy engine is its intended first target |

The two agents were defined in increment 1 and have not yet been used. That is
a gap, not a decision, and it is the first thing to close before the pull
request.

---

## 6. Defects found

One, recorded in `../defect-log.md`.

**8. Two specified fields were absent from the registry.** `ConditionField`
held 14 fields where `../design/policy-engine.md` section 3.2 specifies 16:
`context.season` and `context.request_type` were missing, so the
specification's own worked example — boost dresses in summer — could not be
expressed at all. No test caught it because no test used those fields.

Severity major. Both fields added and resolved from `EvaluationContext.Request`;
`ContextFieldTest` now asserts the registry's size against the number the
specification states, so the two cannot drift apart unnoticed again.

This is a fourth root-cause category in the log: **silent divergence from a
written specification.** The exhaustive switch protects against adding a field
without resolving it, but nothing protected against a field specified and never
added.

It is also the one defect so far that **could not be fixed test-first**. A test
naming `ConditionField.CONTEXT_SEASON` does not compile until that constant
exists, so the production change had to come first and the test could only be a
regression test afterwards. That is a limit of the practice on type-level
changes rather than a lapse in discipline.

---

## 7. Retrospective

Implementation was markedly faster than in increment 2 — half the estimate on
both stories — and the reason is that the test tables in
`../design/policy-engine.md` had already been written. Implementing against a
written target is a different activity from designing while implementing.

No test-harness defects this increment, against five in increment 2. The
policy engine is plain Java with no Spring involvement, which removes the
framework-version surface that produced most of increment 2's defects, and the
tests came before the code rather than after it.

The gap to close: neither review agent has been run, although both were
defined in increment 1. The review is this project's documented substitute for
pair programming, so leaving it unused undermines a process claim rather than
merely skipping a nice-to-have.

---

## 8. Exit criteria

| Criterion | Status |
|---|---|
| Hard exclusions cannot be overridden by any adjustment | Met |
| Evaluation deterministic under shuffled policy order, bit for bit | Met |
| Total adjustment capped; ranking ties broken deterministically | Met |
| Conditions on null attributes evaluate false without throwing | Met |
| Invalid policies rejected with every violation reported and a path each | Met |
| Field registry matches the specification | Met |
| Policies persisted and administrable over the API | Not started |
| Attribution rows written for every policy effect | Not started |
| `reviewer` agent run on the branch diff | Not done |
| Pull request opened against `main` | Not done |
