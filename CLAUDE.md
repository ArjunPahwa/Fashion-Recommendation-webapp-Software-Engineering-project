# Fashion Recommendation Platform — Project Constraints

This file is the authoritative set of constraints for all work in this repository,
including work done by AI coding assistants. It is version-controlled on purpose:
its git history is the prompt-engineering record required by the project brief.

I (the student) own the architecture. AI assistants implement against the design
and constraints stated here. Where this file and a suggestion conflict, this file wins.

---

## 1. Service boundaries (hard rule)

- **Spring Boot** owns all decision logic: authentication, authorization, CRUD,
  the policy engine, recommendation orchestration, ranking, profile management,
  job scheduling, and explanation validation. It is the only service that talks
  to PostgreSQL.
- **Ollama** is a capability provider only. It returns generated text and
  **makes no decisions**: whether an explanation is acceptable is decided by
  the validator in Spring Boot, never by the model.
- **React** talks only to Spring Boot. It never calls Ollama directly.

The rule behind all of this: no component outside Spring Boot decides
anything. Anything else supplies raw material — embeddings, candidate lists,
scores, text — and Spring Boot decides what to do with it. If a feature seems
to need decision logic elsewhere, the design is wrong.

### Why there is no FastAPI service

The proposal specified a Python FastAPI service for model inference, visual
retrieval and BPR. It is deliberately not built, decided on 2026-12-08.

The research pipeline had already written its output to disk: ranked candidate
lists per customer with scores, and the ViT-B/16 product embeddings. Candidate
retrieval is therefore a lookup or an in-memory scan, not inference. A full
brute-force scan of 4,982 products at 768 dimensions measures 2.29 ms at the
median, which is well inside the 500 ms p95 budget and is the measurement that
replaces FAISS as well.

So the service would have held no model and made no decision: it would have
read files and forwarded them over HTTP, adding a process to run, a network
hop, and a failure mode, in exchange for nothing. The proposal's own section 6
states the offline/online split that makes this the consistent choice — expensive
work precomputed, requests only retrieve, apply policies and rank.

What is lost, and is accepted: the orchestrator's timeout and partial-failure
paths no longer have a real network boundary to fail at. They are still
specified, implemented and tested, and BPR returning nothing for a customer the
model never saw exercises the empty-source path with a genuine cause.

### Candidate sources

| Source | New account | Imported customer | Where it comes from |
|---|---|---|---|
| `POPULARITY` | yes | yes | `product.purchase_count`, migration V2 |
| `VISUAL` | yes, once they interact | yes | computed live: profile vector against the in-memory product vectors |
| `BPR` | no | yes | precomputed lists from the research pipeline |

`VISUAL` has exactly one code path. Serving imported customers from the
precomputed lists and new accounts from a live computation would be two
implementations of one idea that could disagree, and the live path costs
2.29 ms.

`BPR` is empty for a customer the model was never trained on. That is the
cold-start limitation of matrix factorisation, stated rather than engineered
around; the orchestrator continues with the sources that did return.

## 2. Package structure (Spring Boot)

Base package: `com.example.softwareproject`

```
com.example.softwareproject
├── config/              Spring configuration, security config, beans
├── security/            JWT filter, token service, RBAC, password encoding
├── catalog/             products, categories, attributes
├── customer/            accounts, preferences, interactions, wishlists
├── policy/              POLICY ENGINE — rule model, schema validation,
│                        evaluation, conflict resolution, dry-run preview
├── orchestration/       source selection, timeouts, fallbacks, merging,
│                        provenance, workflow run records
├── ranking/             normalization, hybrid scoring, diversity re-ranking,
│                        profile updates with time decay, cold start
├── explanation/         evidence building, prompt construction, claim
│                        validation, retry, template fallback, caching
├── scheduling/          job definitions, dependencies, state machine,
│                        retries, duplicate-run prevention
└── common/              error handling, logging, shared types
```

Rules:
- Each package above has a matching test package under `src/test/java`.
- `policy`, `ranking`, and `orchestration` contain **no Spring annotations on
  the core logic classes** — they are plain Java, constructed with their
  dependencies, so they are unit-testable without a Spring context.
  - Clarified in increment 3, because the original wording left "core logic"
    to interpretation. The rule binds the classes that decide anything: in
    `policy` those are `CandidatePolicyEvaluator`, `ConditionEvaluator`,
    `PolicyValidator` and `PolicyDefinitionCodec`, every one of which its
    tests construct with `new` and no application context. It does not bind
    the adapters that connect them to the outside — `PolicyEntity`,
    `PolicyStore`, `PolicyAdminController` — which are annotated and belong in
    the same package because they have no meaning apart from it. The test for
    whether the rule is being honoured is whether the deciding classes can be
    tested without Spring, not whether the package imports it.
- No cross-package access to another package's internals. Talk through its
  public service interface.

## 2b. Request and response types

DTOs live in the package of the feature they belong to, beside the controller
that uses them, rather than in a `dto` or `api` package of their own. The
project is organised by feature throughout and the HTTP surface is part of a
feature, not a layer across all of them.

Four rules, each of which exists because breaking it is easy and the damage is
invisible until something downstream changes:

- **An entity is never returned from a controller.** Returning one publishes
  the database schema as the API and makes a column rename a breaking change.
- **A service's own types are never returned from a controller either.** This
  was being broken: both importers' `ImportSummary` records, which a service
  returns to its caller, were serialised straight to HTTP, so changing what an
  importer reports internally would silently have changed the API. Each
  endpoint now has a response record of its own.
  An enum may appear in a response: its constants are the API's vocabulary,
  and renaming one is a visible change. A record from another layer may not:
  its fields are someone else's shape. Clarified after defect 23, where two
  policy-engine records were still serialised directly; `ResponseTypesTest`
  enforces it.
- **Every request record carries its own validation annotations**, and every
  field that the application needs is `@NotNull` or `@NotBlank`. The request
  mapper ignores unknown keys, so a misspelled field name is otherwise a
  silently defaulted value rather than a rejected request.
- **Requests and responses are records**, not classes with setters. They are
  values that cross a boundary once.

## 3. Policy engine rules (non-negotiable)

- Policies are stored as structured JSON and **validated against a fixed schema**
  before being saved or evaluated.
- **No arbitrary code execution.** No scripting engine, no expression language
  (no SpEL, no JEXL, no Nashorn), no reflection-driven dispatch on rule content.
  Conditions and actions come from a closed, enumerated set.
- Rule types: `hard` (exclusion) and `soft` (score adjustment).
- **Hard exclusions always override soft adjustments.** A hard-excluded product
  can never appear in output, whatever its score.
- Soft policies apply in priority order; ties break by policy identifier;
  total adjustment is capped.
- Evaluation is **deterministic**: the same inputs and the same enabled policy
  set must always produce the same output and the same ordering.
- **Every recommendation records which policies fired**, for explainability and
  debugging. No silent policy effects.
- Dry-run preview must not mutate any state.

## 3a. Retrieval and profile rules (settled)

**Candidate retrieval is behind an interface.** `CandidateSource` has one
implementation per source, resolved by the orchestrator; no source is
hard-wired into it.

**There is no FAISS implementation**, decided 2026-12-08 against a
measurement. A brute-force scan of the whole catalogue — 4,982 products at 768
dimensions — measures 2.29 ms at the median and 2.56 ms at p95 over 1,000
warmed runs, against the 500 ms p95 target in section 7. An index would
optimise something that is not a cost. The evaluation reports that
measurement; it does not compare two retrievers, because only one exists.

**Customer profiles are stored, not recomputed per request, and are rebuilt
from history whenever they are written.** The profile row holds
`profile_vector`, `last_updated` and `interaction_count`. On a new interaction
the whole profile is recomputed from the customer's stored history: every
interaction's embedding, weighted by its kind and decayed by its age, summed in
a fixed order and normalised. Settled 2026-12-10, replacing the incremental
update this section first specified. The code had always rebuilt; the document
said otherwise until the increment 6 review found it.

Why rebuild rather than update incrementally, strongest reason first:

1. **Correctness under changing history.** Since defect 32, a re-import
   deletes and replaces a customer's `IMPORTED` rows. An incrementally
   maintained vector cannot un-add a contribution, and has no way to notice
   that it should. A rebuild reads the history as it now is.
2. **Idempotence.** A retried or replayed write double-counts an incremental
   update. A rebuild is a reduction over a fixed input, so running it twice is
   running it once. The scheduler's retries depend on this.
3. **Floating-point accumulation** across thousands of writes, which is what
   the project's determinism guards exist to prevent (for example, summing
   interactions in a fixed order). Secondary now.

The optimisation is also unnecessary: rebuilding all 2,000 profiles takes
1,097 ms at its measured maximum (`docs/measurements.md` section 3), so one
profile costs well under a millisecond.

Time decay is **not** a reason, and an earlier version of this section said
it was. Decay is `0.5^((now - t) / h)` with one `now` shared by every term.
Moving `now` multiplies every term by the same factor, and normalisation
removes it. So a stored profile does not change with time alone. The
exceptions are float rounding, the clamp on future-dated interactions, and
the cut-off once every term has decayed below `MINIMUM_NORM`, at roughly 40
half-lives (about nine years at 90 days). Found by the increment 7 review.

A scheduled reconciliation job rebuilds every profile. It runs nightly at
03:00 UTC (migration V10). It corrects divergence that arises outside the live
path, not drift over time:

- re-imports, which replace history behind a profile;
- catalogue vector reloads, which change the embeddings a profile was built
  from;
- bugs.

The live path cannot miss: the interaction insert and the profile write share
one transaction. Nightly is a cheap safety net over events that are
infrequent and triggered by an administrator. Cron expressions are read in UTC,
the zone of the scheduler's own clock, whatever the host's zone.

**Which jobs are seeded enabled is decided by what a job does.** A job that
replaces or destroys data is seeded disabled and waits for a person to enable
it: `CATALOGUE_IMPORT` and `CUSTOMER_IMPORT`, which rewrite the catalogue and
imported history. An idempotent maintenance job may be seeded enabled:
`PROFILE_RECONCILIATION`, where running twice is the same as running once.
Settled 2026-12-10. This supersedes the wording in V5's comment, that every job
waits for an administrator; V5 itself is not edited, because changing an
applied migration changes its checksum.

There must be a test asserting that the same history gives the same profile,
bit for bit, whatever order it arrives in. This replaces the
incremental-against-recompute epsilon test, which has nothing to compare now
that there is one computation (`ProfileCalculatorTest`, "Interactions in any
order give the same profile, bit for bit").

## 4. Testing rule

- **No implementation without a failing test first.** Write the test, watch it
  fail, then implement. This is the XP practice being claimed in the report and
  the primary defence against defects in AI-generated code.
- Unit tests must not need a Spring context or a database where the logic is pure.
- The policy engine requires explicit tests for: priority ordering, hard-vs-soft
  precedence, conflicting rules, enabled/disabled policies, adjustment capping,
  tie-breaking, and dry-run isolation.
- The orchestrator requires tests for: source selection, per-source timeout,
  single-source failure, total failure, fallback paths, and candidate merging
  with provenance preserved.
- The scheduler requires tests for: dependency ordering, retry on failure,
  duplicate-run prevention, and every state transition.
- The explanation validator requires tests for: a valid claim passing, a
  fabricated count failing, retry exhaustion, and template fallback.
- Integration and API tests run against a real PostgreSQL, not H2.
- CI runs the full suite on every push. A red build is fixed before new work.

## 5. Security

- JWT-based authentication. Tokens signed with a secret from configuration,
  never hard-coded, never committed.
- Role-based access control: `CUSTOMER` and `ADMIN`. All policy management,
  job management, and dry-run endpoints are `ADMIN` only.
- BCrypt password hashing. Plaintext passwords are never logged or stored.
- Every endpoint validates its input (Jakarta Bean Validation).
- Authorization is checked server-side on every request. Never trust a
  client-supplied role, user id, or customer id.
- No secrets in the repository. No credentials in `application.properties` —
  use environment variables or a local untracked profile.

## 6. Data and licensing

- The H&M dataset is used under its Kaggle competition terms for academic work.
  **Raw data, product images, model checkpoints, and embeddings are never
  committed.** They are regenerated by the pipeline scripts.
- A small synthetic fixture dataset **is** committed, so that tests and CI run
  without Kaggle credentials.
- Scope (settled):
  - products imported: 4,982 (catalogue from the research pipeline)
  - customers imported: 2,000 (subset of the 350,520 eligible; BPR is still
    trained offline on the full set, so the imported customers' factors remain
    valid and no retrain is needed)
  - visual model shipped: plain ViT-B/16, 768-dim embeddings. Not fine-tuned —
    fine-tuning measurably reduced ViT recommendation quality in the research
    results (Precision@10 0.001357 plain vs 0.001065 fine-tuned)
  - cold start is exercised by newly registered customers, who have no history;
    low-history customers are deliberately not imported

## 7. Non-functional targets

- p95 recommendation latency under 500 ms with a warm cache, measured per
  pipeline stage and reported with the method used.
- Expensive work is offline: embeddings, index build, BPR training. A request
  only retrieves candidates, applies policies, and ranks.
- Explanations are generated asynchronously and cached. They never block a
  recommendation response.
- Graceful degradation: if a candidate source returns nothing, times out or
  fails, the system still returns recommendations from the sources that did,
  and says so in the response metadata. `POPULARITY` is the floor and depends
  on nothing but the database. The same applies when the LLM is unavailable:
  explanations fall back to templates and the response says so.
- Structured logging with a correlation id per request. Policy decisions,
  source failures, and job transitions are all logged.
- Centralized error handling. No stack traces in API responses.
- REST APIs documented via OpenAPI.

## 8. Out of scope (do not introduce)

Kafka, Redis, message queues, multiple service instances, service mesh,
distributed scheduling, Kubernetes, production cloud deployment, a second
database. Deployment is Docker Compose on one machine.

If something here looks necessary, raise it as a scope decision — do not add it.

## 9. Working agreement for AI assistants

- Read this file before starting any task.
- State the plan before writing code for anything beyond a trivial change.
- Do not invent requirements. If a decision is missing here, ask; do not guess
  and proceed.
- **The design decisions are the author's, not the assistant's.** This is an
  assessed project and the author defends it orally, so a decision made
  silently by an assistant is worse than no decision: it leaves the author
  explaining reasoning they did not form. Before implementing, put the fork to
  the author with the realistic options and what each costs, recommend one and
  say why, and then build what they choose. Record the choice and its reason
  in the increment log as theirs.
  - This applies to anything a reader could reasonably ask "why did you do it
    that way?" about: data modelling and schema changes, algorithms and
    formulas, error semantics and status codes, security and credential
    handling, what counts as valid input, library and format choices, and the
    boundaries between components.
  - It does not apply to mechanical work with one sensible answer — naming,
    where a file goes, test structure, following a convention already in the
    codebase. Asking about those wastes the author's attention, which is the
    scarce resource.
  - Direction is checked the same way. At the start of a piece of work, say
    what it covers and what it leaves out, and before moving on to the next
    one, say what comes next and why that order. If the plan in
    `docs/process/delivery-plan.md` is about to be departed from, say so and
    get agreement rather than quietly re-prioritising.
  - When the author is not there to ask and the work cannot wait, take the
    most defensible reading, say plainly at the top of the work which reading
    was taken, and flag it for confirmation. Never present an assumption as
    settled.
- Do not add dependencies without being asked.
- Do not write code that violates section 1 or section 3, even if asked to in
  passing — point out the conflict instead.
- Never commit secrets, dataset files, model weights, or generated artifacts.
- **A merged migration is never edited, not even its comments.** Flyway
  checksums the whole file, so an edit breaks every database that already
  applied it, while fresh databases, the test suite and CI stay green
  (defect 37). A correction becomes a new migration, or goes in the design
  documents.
- Never commit to `main`. Every increment is done on its own branch and merged
  by pull request — see section 9a.

## 9a. Git workflow (hard rule)

**`main` is never committed to directly.** It changes only by merging a pull
request. This is not ceremony: the pull request is where the review happens,
and the review is the documented substitute for pair programming, which this
project does not adopt (`docs/process/xp-practices.md` section 4).

### One branch per increment

Before the first commit of an increment, create its branch:

```
git switch -c increment/NN-short-name
```

For example `increment/03-policy-engine`, `increment/04-orchestrator`. The
number matches the increment log in `docs/ai-log/increment-NN.md`.

If work has already begun on `main` by mistake, move it before pushing:

```
git branch increment/NN-short-name      # keep the commits
git reset --hard <last commit that belongs on main>
```

### Commits on the branch

- Test-first means two commits per story, in this order: the failing test,
  then the implementation. Both on the branch. That ordering is the evidence
  the process claim rests on, so it must not be squashed away.
- Commit at the end of every working session, however small.
- Never amend or force-push a commit that is already on the remote.

### Closing an increment

1. Run the full suite, not only the tests for the change just made.
2. Run the `reviewer` agent on the branch diff against `main`
   (`git diff main...HEAD`) and record its findings in the increment log.
3. Record any defects found in `docs/defect-log.md`.
4. Write `docs/ai-log/increment-NN.md` while the detail is fresh.
5. Push the branch and open the pull request:

```
git push -u origin increment/NN-short-name
gh pr create --base main --head increment/NN-short-name \
  --title "Increment NN: <theme>" \
  --body "See docs/ai-log/increment-NN.md"
```

6. Tag after the merge: `git tag -a iteration-NN -m "<theme>"`.

The pull request body points at the increment log rather than repeating it, so
there is one description of the increment and not two that can disagree.

## 10. Settled decisions

| Decision | Settled as |
|---|---|
| Customers imported | 2,000 |
| Visual model | Plain ViT-B/16 (not fine-tuned) |
| FAISS | Dropped 2026-12-08 against a measurement: brute force is 2.29 ms median at this catalogue size. See section 3a |
| Customer profiles | Stored, rebuilt from history on every write, nightly reconciliation job (section 3a) |
| Migration tool | Flyway (plain SQL, Postgres only) |
| Java version | 21 |

### Dependencies to add to pom.xml

| Dependency | For |
|---|---|
| `spring-boot-starter-validation` | Input validation on every endpoint |
| `flyway-core` + `flyway-database-postgresql` | Schema migrations |
| A JWT library | Token issue and verification |
| `springdoc-openapi` | OpenAPI documentation |
| `caffeine` | In-process caching (Redis is out of scope) |
| Testcontainers | Integration tests against real PostgreSQL |

**Known hazard:** Spring Boot 4 moved to Jackson 3.x. A JWT library that
bundles a Jackson 2 serializer can clash. Resolve this in increment 1 rather
than discovering it mid-project.

## 11. Still open

- [ ] Time-decay half-life and interaction-type weights for profile updates
- [x] Reconciliation job frequency: nightly at 03:00 UTC, settled 2026-12-10.
  One run takes 1,097 ms at its measured maximum (`docs/measurements.md`
  section 3). It corrects divergence from outside the live path, such as
  re-imports, catalogue reloads and bugs, which are infrequent and triggered
  by an administrator. Profiles do not go stale with time (section 3a)
- [ ] Policy adjustment cap value
