# Seven-Day Delivery Plan

Written 2026-12-04. Code deadline 2026-12-11. Report due later.

Available: roughly 2 to 3 hours per day, 7 days — about 14 to 21 hours. With AI
assistance absorbing boilerplate, that is approximately 5 ideal days of
effective capacity against a 53.5 ideal-day backlog.

**Therefore roughly 90% of the backlog will not be built this week.** This
document records what is built, what is cut, and why, decided in advance rather
than discovered on the final day.

---

## 1. Principle for the cut

What survives is whatever demonstrates the contribution the proposal was
approved for: **a configurable policy engine that changes recommendation
behaviour without code changes**, inside an application that genuinely runs.

What goes is infrastructure that is defensible as designed-not-built: the
scheduler, FAISS, async pipelines, caching, and the richer screens. These are
fully specified in `docs/design/`, so the design work is evidenced even where
the code does not exist.

This matches the drop order already agreed in `product-backlog.md`, extended
further because the constraint is far tighter than that order anticipated.

---

## 2. What gets built

| # | Item | Ideal days |
|---|---|---:|
| 1 | Schema, Flyway migrations, Docker Compose with PostgreSQL | 0.75 |
| 2 | Registration, sign-in, JWT, RBAC | 0.75 |
| 3 | Product catalogue endpoint plus import of 4,982 products and 2,000 customers | 1.00 |
| 4 | **Policy engine** — JSON schema validation, hard-then-soft two-pass evaluation, priority and tie-break ordering, adjustment cap, attribution | 1.50 |
| 5 | Orchestrator — two sources, weighted RRF fusion, rescaling, timeout and fallback | 0.75 |
| 6 | Recommendation endpoint and policy admin API | 0.50 |
| 7 | Explanation validator — pure validation logic, template fallback, LLM call optional | 0.50 |
| 8 | Minimal UI — catalogue, recommendations, policy list with enable toggle | 0.50 |
| 9 | CI, README, iteration logs, tags | 0.25 |
| | **Total** | **6.50** |

Over the 5-day estimate by about 30%. Item 8 shrinks first, then item 7.

### Reductions inside what is built

- **Two candidate sources, not four.** `POPULARITY` from PostgreSQL and one of
  `VISUAL` or `BPR` from precomputed research artifacts. Fusion with two
  sources exercises the same code path as four.
- **Brute-force retrieval only.** The `CandidateRetriever` interface stays, so
  the extension point is real, but no FAISS implementation. Report the measured
  brute-force latency as the justification.
- **Profiles precomputed, not incrementally updated.** Load the profile vectors
  from the research artifacts. Incremental decay is specified but not built.
- **Explanation LLM call is optional.** The validator and template fallback are
  pure logic and fully tested with a stubbed model. If Ollama is running, real
  generation works; if not, the system templates. This keeps the interesting
  part — verification — without depending on local inference inside the budget.
- **UI is minimal and may be server-rendered.** Three views. React only if it
  costs no more than the alternative.

---

## 3. What is cut — designed, not built

| Item | Specified in | Why cut |
|---|---|---|
| Job scheduler entirely | `scheduler.md` | Largest infrastructure cost, least visible in a demo |
| FAISS implementation | `orchestrator.md` | Unjustified at 4,982 products; brute force is the measured answer |
| Incremental profile updates with time decay | `CLAUDE.md` §3a | Needs the reconciliation job and epsilon test to be meaningful |
| Profile reconciliation job | `scheduler.md` | Depends on the scheduler |
| Policy dry-run preview | `policy-engine.md` §7 | Already first in the agreed drop order |
| Pre-retrieval and post-ranking policy scopes | `policy-engine.md` §2 | Candidate scope alone demonstrates the engine; the others are specified |
| Diversity re-ranking | `policy-engine.md` §4.5 | Build only if time remains after item 8 |
| Async explanation generation and caching | `explanation-validator.md` §6 | Synchronous with a short timeout is adequate at this scale |
| Explanation attempt metrics table | `explanation-validator.md` §7 | Valuable for the report; build only if time remains |
| Wishlist, responsive polish, admin screens | backlog | Cosmetic against the contribution |
| Re-running recommendation quality evaluation | backlog | The research project already produced these numbers; cite them |

Everything in this table has a written specification. The report states plainly
which items were implemented and which were designed under a documented time
constraint. That is scope management, and it is a better answer than silently
delivering less.

---

## 4. Iterations

Three iterations, so there are three sets of iteration artifacts for the
report rather than one undifferentiated week.

### Iteration 1 — days 1 to 2: it runs

Schema and migrations · Docker Compose with PostgreSQL · registration and
sign-in · JWT and RBAC · CI green.

Exit: an empty database reaches current schema by migration alone; a customer
can register and sign in; an administrator is refused customer endpoints and
the reverse; CI passes on push. Tag `iteration-01`.

### Iteration 2 — days 3 to 5: it recommends, and policy governs it

Product and customer import · catalogue endpoint · policy JSON schema and
validation · hard-then-soft evaluation with ordering, cap and attribution ·
two-source orchestrator with RRF fusion and rescaling · recommendation
endpoint · policy admin API.

Exit: a recommendation request returns ten products; enabling a policy that
excludes a product group changes the result with no code change and no
restart; attribution rows record which policies fired; the determinism test
passes under shuffled policy input order. Tag `iteration-02`.

This is the iteration that must not be compressed. It is the approved
contribution.

### Iteration 3 — days 6 to 7: it explains itself and can be seen

Explanation evidence building, validation, template fallback · minimal UI ·
latency measurement per stage · README · iteration logs · retrospectives.

Exit: every explanation shown has been validated against evidence or is a
template; three views work; p95 latency is measured and recorded. Tag
`iteration-03`.

---

## 5. Daily discipline under a 2-to-3-hour budget

- **One story at a time, finished.** A half-built story at deadline is worth
  nothing; a smaller finished one is worth full marks for what it covers.
- **Test first still holds**, but the test tables in `docs/design/` are already
  written — pick the rows for today's story and implement them. The design work
  is what makes this affordable.
- **Commit at the end of every session**, however small. The commit history is
  evidence for the report and it is the thing that cannot be reconstructed.
- **Write the iteration log at the end of each iteration**, not in the final
  hour. Three short honest logs beat one invented narrative.
- **Day 7 is buffer, not scope.** If days 1 to 6 run long, day 7 absorbs it. If
  they do not, day 7 adds the diversity re-ranking or the metrics table.

---

## 6. Risk register

| Risk | Likelihood | Mitigation |
|---|---|---|
| Jackson 3.x clash with the JWT library | High | Resolve in iteration 1, day 1. Pick a library with no bundled Jackson serializer if needed |
| Dataset import slower than expected | Medium | Import a fixture subset first; the full import is a later story |
| Policy engine takes longer than 1.5 days | Medium | It is the contribution; take the time from the UI and the explanation validator, never from this |
| Spring Boot 4.2 behaviour differing from 3.x documentation | Medium | Prefer the official 4.x reference; treat AI suggestions written for 3.x with suspicion and log any such defect |
| Nothing demonstrable by day 7 | Low if iterations are respected | Iteration 1 alone is demonstrable; each iteration ends shippable |

The fourth risk deserves emphasis. Spring Boot 4 is recent, with Jakarta EE 11,
Jackson 3, and renamed starters. An AI assistant's training data is largely
Boot 3. Expect generated configuration that is subtly wrong, and record those
instances in `docs/defect-log.md` — they are precisely the evidence the brief
asks for about verifying AI output.

---

## 7. What to tell the supervisor

The proposal was approved with a wider scope than one week allows. The report
should state, without hedging, which features were implemented and which were
specified but not implemented, with the agreed drop order and the time
constraint as the reason.

A project that specifies four subsystems, implements the one that carries the
contribution, and documents the decision is stronger than one that half-builds
all four.
