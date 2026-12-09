# Increment 1 — project setup and foundation

**Dates:** 2026-12-04
**Tag:** `iteration-01`

Goal: a project that builds, a schema that is reproducible from an empty
database, and a test suite that runs. No user-facing functionality.

An infrastructure increment rather than a feature one. Justified by how
little capacity the project has: discovering a framework or test-harness
problem at the start costs an hour, and discovering it near the end costs an
increment.

---

## 1. Stories

| ID | Story | Priority | Est | Actual | Status |
|---|---|---|---:|---:|---|
| S-01 | Versioned schema, reproducible from an empty database | Must | 1.0 | 0.5 | Done |
| S-06 | CI runs the suite on every push | Must | 0.5 | 0.25 | Workflow written, first run pending |

Also delivered, not originally tracked as stories: Docker Compose for local
PostgreSQL, environment-driven configuration, and the shared integration-test
base class.

### Changes to the plan during the increment

| Change | Reason |
|---|---|
| Available capacity was established | `docs/process/delivery-plan.md` was written in response: the backlog was reduced to fit, with the drop order agreed in advance rather than improvised later |
| Testcontainers initially dropped, then restored | See defect 1. It was removed when its dependency declaration failed, then reinstated with explicit versions for Testcontainers 2.0.5 |
| Java 17 raised to 21 | Boot 4.2 runs on 17, but 21 is the recommended LTS and 17 is expected to be deprecated in later 4.x releases. Changed while the project was still empty |

---

## 2. Design decided before implementation

All four Category 3 specifications were written before any code:

- `docs/design/policy-engine.md` — rule schema, three evaluation scopes,
  two-pass evaluation, ten conflict rules, 27 test cases
- `docs/design/orchestrator.md` — rank fusion, provenance, time budgets, 22
  test cases
- `docs/design/scheduler.md` — state machine, dependency rule, 26 test cases
- `docs/design/explanation-validator.md` — structured-output validation, 26
  test cases

`V1__initial_schema.sql` is a reconciliation of the DDL fragments from those
four documents, minus the scheduler tables, which are omitted because the
scheduler is specified but not implemented this cycle.

Two decisions emerged from writing the policy engine and orchestrator
specifications together, and would not have been caught separately:

- RRF fused scores are around 0.016 at rank 1, while policy boosts are around
  0.20. Without rescaling the fused score to [0,1] before policy evaluation,
  any soft policy would completely dominate retrieval (`orchestrator.md` §3.4)
- `ADJUSTMENT_CAP` only becomes interpretable after that rescaling, so it is
  left as configuration rather than fixed as a constant

---

## 3. Schema decisions worth recording

**Flyway owns the schema; Hibernate is forbidden from touching it.**
`spring.jpa.hibernate.ddl-auto=validate` makes startup fail when the entities
and the migrations disagree. `update` would let the two drift silently and the
divergence would surface weeks later.

**`policy_application.policy_id` is deliberately not a foreign key.**
Attribution must survive the deletion of a policy; otherwise deleting a policy
would retroactively rewrite the record of past recommendations.

**Product attributes are nullable.** The source metadata has gaps, and the
policy engine specification requires a condition on a null attribute to
evaluate false rather than throw. Nullability is a requirement here, not an
oversight.

**`policy.enabled` defaults to false.** A new policy is inert until an
administrator enables it, so a policy cannot take effect merely by being
created.

**`customer.source_customer_id` is a partial unique index.** Imported research
customers carry the dataset identifier; accounts registered through the
application carry null. A plain unique index would permit only one null.

---

## 4. AI tooling

| Tool | Used for |
|---|---|
| Claude (web, then Claude Code CLI) | Specification drafting, schema reconciliation, test-harness setup, build configuration |

---

## 5. Constraints given

`CLAUDE.md` was committed before any code and revised once in this increment.
Its git history is the prompt-refinement record.

| Commit | Change |
|---|---|
| initial | Service boundaries, package structure, policy engine invariants, test-first rule, security rules, out-of-scope list, open decisions |
| settle | Open decisions resolved: 2,000 customers, plain ViT-B/16, retrieval behind an interface, stored profiles, Flyway, Java 21. Added §3a with retrieval and profile rules |

The constraint that did the most work was §1, the service boundary rule. It
removed an entire class of suggestion — decision logic in the Python service —
without needing to re-argue it each time.

---

## 6. Verification

### Independent verification of the migration

Before the migration was committed it was applied to an empty PostgreSQL 16
instance, and each constraint was probed with deliberately invalid inserts: a
two-element profile vector, a role of `WIZARD`, an interaction kind of
`SNIFF`, a policy scope of `SOMEWHERE`, and a duplicate email differing only
in case. All five were refused; two valid inserts were accepted. The DDL was
not trusted on inspection alone.

### Tests

| Test class | Cases | Covers |
|---|---:|---|
| `SchemaMigrationTest` | 7 | Migration completeness, Flyway history, case-insensitive email uniqueness, 768-dimension profile constraint, role constraint, policy default-disabled, policy scope constraint |
| `SoftwareProjectApplicationTests` | 1 | Context loads |

### Defects found

Two, recorded in `docs/defect-log.md`.

1. **Testcontainers dependencies declared with no version.** Maven refused to
   read the project. Root cause: Spring Boot 3's parent manages Testcontainers
   versions; Boot 4.2's does not. Severity major.

3. **AssertJ assumed unavailable — withdrawn, not a defect.** A test was
   rewritten to avoid AssertJ on the assumption that Boot 4's split test
   starters no longer provide it. It does provide it, as increment 2
   demonstrated. Kept in the log as an over-correction rather than deleted.

Both point the same way: assumptions correct for Spring Boot 3 and wrong for
4.2. Mitigation adopted — check the registry for versions and the 4.x
reference for package locations before declaring a dependency.

---

## 7. Retrospective

Writing the four specifications first was expensive against this project's
capacity and paid for itself immediately: the schema took half a day instead of a day
because the tables were already decided.

That up-front design is a real departure from XP's simple-design practice, and
it is recorded as such in `docs/process/xp-practices.md` §5. The honest
description of this project's process is plan-driven design with agile
delivery.

Establishing the available capacity before writing any code was the single
most useful thing that happened. It forced the scope cut up front rather than
under pressure later.

What to do differently: verify library versions and package locations against
the registry and the 4.x reference, rather than assuming the framework parent
manages them. Both of this increment's log entries would have been avoided by
one lookup each.

---

## 8. Exit criteria

| Criterion | Status |
|---|---|
| Project builds on Java 21 with Spring Boot 4.2 | Met |
| Empty database reaches current schema by migration alone | Met — verified by test and by hand |
| Schema constraints demonstrably enforced | Met — 7 tests |
| Local PostgreSQL starts from one command | Met — `docker compose up -d` |
| No secrets in the repository | Met — JWT secret and admin credentials come from the environment, with no defaults |
| CI workflow exists | Met; first run pending |
