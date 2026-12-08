# Prompt log and decision record

Proposal section 8 commits to keeping "a prompt log with the high-level system
prompts and constraints (architecture rules, package structure, coding
standards, security requirements) and how each was refined", and to recording
that "architectural ownership" of the design stays with the author. This file
is that record.

It has two halves. The first is how the AI assistants are constrained and how
those constraints changed. The second is the decisions I made, what the
alternatives were, and why I chose as I did — so that the reasoning in the
report is reasoning I actually formed, not reasoning reconstructed afterwards
from the code.

---

## 1. How this project prompts an AI

The approach is **standing constraints in a file, not instructions in a chat**.

`CLAUDE.md` at the repository root is read by the assistant before any task.
It holds the architecture rules, the package structure, the policy engine's
invariants, the testing rule, the security requirements, the licensing rules
for the dataset, and the git workflow. A chat instruction is forgotten when the
conversation ends; a constraint in a tracked file is re-read every session and
its revisions are visible in `git log`.

That file's history is therefore the primary evidence for this section of the
report. What follows is a summary of why each revision was needed; `git log -p
CLAUDE.md` has the exact text.

### Revisions to the constraint file

| # | Revision | What prompted it |
|---|---|---|
| 1 | Initial version: service boundaries, package structure, policy engine invariants, testing rule, security, dataset licensing, NFR targets, out-of-scope list | Written before implementation, so the assistant had the architecture as a constraint rather than inferring it from code |
| 2 | Section 9a, git workflow as a hard rule: never commit to `main`, one branch per increment, two commits per story (failing test, then implementation), never squashed, pull request for review | Work was landing without a branch. The two-commit rule exists because squashing destroys the evidence that the test came first |
| 3 | Section 2 clarified: "no Spring annotations on the core logic classes" now names which classes it binds and states the test for compliance | The original wording left "core logic" to interpretation, and the assistant annotated `PolicyStore` and the admin controller while leaving the engine clean. That was arguably within the rule and arguably not, which means the rule was underspecified |
| 4 | Section 9: **the design decisions belong to the author**. The assistant puts the fork, the options and a recommendation, then builds what I choose. Mechanical choices are excluded | The assistant had been deciding and documenting afterwards. For an assessed project defended orally, a decision made silently is worse than no decision: it leaves me explaining reasoning I did not form |
| 5 | Section 1 rewritten: the FastAPI service removed, the three candidate sources tabulated, the cold-start limitation stated | A decision of mine (see below) that changed the architecture the constraint file was describing |

### What the assistant is not trusted with

Three rules exist because of specific failures, recorded in
`docs/defect-log.md`:

- **Verify the framework surface, do not recall it.** Three of the first nine
  defects came from the assistant writing imports and dependency declarations
  from memory against Spring Boot 4, which moved packages and stopped managing
  some versions. The rule now is to check the classpath, the local repository,
  or the documentation first.
- **A fix that passes the test which motivated it is not evidence the fix is
  correct.** Defect 7 passed in isolation and broke the suite.
- **Compare the implementation against the written specification, not against
  the tests.** Defect 8 was a field registry with 14 entries where the
  specification said 16; no test caught it because no test used the missing
  two.

---

## 2. Decision record

Decisions are mine. The assistant's role in each was to lay out the options
and what they cost; where it recommended one, that is noted, and where I went
against the recommendation or pushed back on the premise, that is noted too.

### Process and planning

| Date | Decision | Alternatives | Why |
|---|---|---|---|
| Increment 1 | **XP as the software process**, following the lecture slides, with iteration timing adapted | Scrum; a plan-driven process | The work is one developer on a system whose requirements I already understood; XP's short increments and test-first discipline fit, Scrum's ceremonies need a team |
| Increment 1 | **Pair programming not adopted**, and the AI is never described as a pair | Calling the assistant a pair programmer | The professor ruled this out directly. The Agile Manifesto's value is individuals and interactions; an assistant is a tool. Code review on every pull request is the documented substitute |
| Increment 1 | **Up-front design before implementation**, deviating from XP's incremental design | Emergent design | The policy engine's conflict rules and the orchestrator's fusion had to be decided before either could be written. Writing the two specifications together caught an integration bug before any code existed: fused scores at rank 1 are about 0.016 while a policy boost is 0.20, so any soft policy would have swamped retrieval |
| Increment 1 | **Roughly 90% of the backlog cut, with the drop order agreed in advance** | Starting work and cutting under pressure later | 53.5 ideal days of backlog against a one-week code deadline. Deciding the order while not under pressure is the only time the decision is a good one |
| Increment 3 | **Test-first adopted from increment 3 onward**, not retrospectively claimed for 1 and 2 | Describing the whole project as test-first | I asked the assistant directly whether it was doing test-first; it was not. The practice table in `xp-practices.md` splits the row rather than overstating it |
| 2026-12-07 | **Increment 3 closed on less than it committed**, remainder moved to increment 4 | Holding it open until complete | It bundled three themes against a two-to-three-hour day. The estimate was wrong at the level of scope, not speed, which is a more useful finding |
| 2026-12-07 | **The frontend is a demonstration requirement**, React with three views and real sign-in | A single server-rendered page; dropping it | The delivery plan had ranked the UI first to shrink. That was wrong: I need to demonstrate it |
| 2026-12-08 | **The scheduler core is restored** | Leaving it cut and justifying that in the report | Proposal section 5.3 lists it as part of the main Category 3 contribution, and section 10 commits to dropping the policy preview and admin screens *before* it. The delivery plan had inverted my own stated drop order. Found by re-reading the proposal against what had been built |

### Architecture

| Date | Decision | Alternatives | Why |
|---|---|---|---|
| Increment 1 | **Spring Boot owns every decision**; other components supply raw material only | Letting the ML service rank or filter | If a capability provider decides anything, the configurable policy engine is no longer the thing that controls behaviour, which is the whole contribution |
| 2026-12-08 | **No FastAPI service** | A thin FastAPI over the precomputed lists; FastAPI with live inference | The research pipeline had already written ranked candidate lists and embeddings to disk, so retrieval is a lookup or an in-memory scan. The service would have read files and forwarded them over HTTP: a process, a network hop and a failure mode, for no decision and no inference. Accepted cost: the orchestrator's timeout paths no longer have a real network boundary to fail at |
| 2026-12-08 | **FAISS dropped, with a measurement** | Building the index as the proposal specifies | A brute-force scan of 4,982 products at 768 dimensions measures 2.29 ms at the median against my own 500 ms p95 target. An index would optimise something that is not a cost |
| 2026-12-08 | **ViT-B/16 rather than ResNet-18** | ResNet-18 as the proposal names | Both sets of embeddings exist from the internship work. The proposal's core scope says "one visual model"; this is a substitution, not an addition |

### The policy engine

| Date | Decision | Alternatives | Why |
|---|---|---|---|
| Increment 3 | **A Java validator and a validating codec, not a JSON Schema document** | JSON Schema, as the proposal says | About half the rules are cross-field — whether `GT` is legal depends on the declared type of the field named in the same condition — which a schema cannot express. A schema would have checked the easy half and needed keeping in step with a validator that checked the rest |
| Increment 3 | **An unknown JSON key is refused, not ignored** | Mapper default, which skips unknown properties | A key spelled `operator` instead of `op` would otherwise store a rule with no operator: a policy that silently does nothing, discovered when a recommendation looks wrong |
| Increment 3 | **Fields stored by wire name, never by Java constant name** | Letting the mapper use enum names | Renaming a constant would otherwise invalidate every stored policy |
| Increment 3 | **Reading a definition never throws** | Letting mapping errors propagate | The specification requires an unreadable policy to be skipped with an error recorded. That is impossible if the failure arrives as an exception from a mapping layer: one bad row would fail every recommendation |
| Increment 3 | **An empty condition group matches nothing** | Vacuous truth, the ordinary logical reading | `ALL` over an empty set is normally true, which would make a rule with no conditions apply to every candidate. A rule with no conditions is almost certainly an authoring mistake, and the safe reading of a mistake is "has no effect" |
| Increment 3 | **Popularity as a column added by migration V2** | Counting the `interaction` table | The application holds 2,000 customers; counting its own interactions would measure popularity among the sample rather than in the catalogue. The real figure is 12.7 million purchases, which the application deliberately does not hold |

### Recommendations and profiles

| Date | Decision | Alternatives | Why |
|---|---|---|---|
| 2026-12-08 | **Three sources: popularity, visual, BPR** | Adding a category source as proposal section 5.2 suggests | Two sources exercise the same fusion code as four. A category source can be added later without changing the orchestrator |
| 2026-12-08 | **Visual computed live, one code path** | Precomputed lists; precomputed for imported customers and live for new ones | A live scan costs 2.29 ms and works identically for an imported customer and a new account. Two paths producing the same kind of answer is the thing a reviewer would question first |
| 2026-12-08 | **BPR is empty for new accounts, and that is stated** | Engineering a fallback that pretends otherwise | Matrix factorisation has no factors for a customer the model never saw. It is a real limitation of the technique and it gives the orchestrator's empty-source path a genuine cause |
| 2026-12-08 | **Profiles use interaction weights and time decay**: purchase 1.0, wishlist 0.6, like 0.4, view 0.1, half-life 90 days | A plain mean of purchases, which I had chosen earlier that day | Proposal section 5.4 commits to "interaction weights and time decay". I had agreed to a plain mean before re-reading it; the proposal won. 90 days is roughly a fashion season, which matches the domain and connects to the `context.season` policy field |
| 2026-12-08 | **Imported interaction dates are rebased** so the dataset's last day becomes the import day, gaps preserved | Decaying from each customer's own latest interaction; decaying by position rather than date | The data ends in September 2020. Against wall-clock time every imported purchase is more than six years old and decays to nothing at any sensible half-life — the function working correctly and producing noise for all 2,000 profiles. Declared as a threat to validity: relative recency is preserved, absolute recency is not, so nothing may be concluded about seasonality from these dates |
| 2026-12-08 | **Customers selected from those with BPR candidates** | Selecting by purchase count and checking the overlap afterwards | Selecting from the intersection means it cannot come out empty, and every imported customer exercises all three sources |
| 2026-12-08 | **Wishlists restored** | Dropping them as CRUD that adds nothing to Category 3 | Named in proposal sections 3 and 11. The `interaction` table already allows the kind and an interaction endpoint is needed anyway for profile recomputation |
| 2026-12-08 | **Profiles recomputed on every interaction** | Import-time only; an admin-triggered rebuild | Restores incremental profile updates, cut in increment 1. It is what makes the demonstration interactive rather than static: sign in, interact, watch the recommendations change |

### Security

| Date | Decision | Alternatives | Why |
|---|---|---|---|
| Increment 2 | **No default for the JWT signing key** | A development default | A missing key must be a startup failure, not a weak secret that works |
| Increment 2 | **Unknown email and wrong password are indistinguishable**, in body and in timing | Returning a clearer error | A different response or a faster one tells an attacker which addresses are registered. A dummy BCrypt comparison keeps both paths at around 100 ms |
| Increment 2 | **Role is never bound from a request**; registration can only create `CUSTOMER` | Accepting a role field and validating it | A field that cannot be sent cannot be forged |
| Increment 2 | **Admin seeded from the environment, idempotently**, not by migration | A migration inserting the admin row | A migration would mean committing a password hash |
| 2026-12-07 | **The dataset is never committed** | Committing the subset for reproducibility | The H&M data is licensed for non-commercial academic use and must not be redistributed. `scripts/build_fixtures.py` is the reproduction recipe that stands in for it |

### Decisions still open

- Whether the demonstration seeds one account linked to an imported
  customer's history, or all 2,000 become loginable.
- Whether a fourth, category-based candidate source is added.
- Whether `ADJUSTMENT_CAP` and the default category cap are configuration or
  constants.
