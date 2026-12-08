# Product Backlog

Prioritised using MoSCoW. Estimates in ideal days, half-day granularity.

Only the current iteration is broken into tasks. Later iterations hold stories
at story level; detail is added at the iteration planning session, not now.
Re-prioritisation between iterations is expected and recorded.

**Priority basis:** `Must` means the approved proposal commits to it, or the
system does not function without it. Not "it is interesting to build."

---

## Current iteration

### Iteration 1 — a customer can sign in and browse the catalogue

Goal: a thin vertical slice through every layer. Database, migrations,
authentication, authorization, one real screen. Nothing recommended yet.

Chosen because it exercises the whole stack end to end, which surfaces
integration problems — including the Jackson 3.x and JWT clash flagged in
`CLAUDE.md` §10 — in week one rather than week six.

| ID | Story | Priority | Est |
|---|---|---|---|
| S-01 | As a developer, I have a versioned schema so that the database is reproducible from an empty instance | Must | 1.0 |
| S-02 | As a visitor, I can register an account so that I can use the system | Must | 0.5 |
| S-03 | As a customer, I can sign in and receive a token so that my session is authenticated | Must | 1.0 |
| S-04 | As an administrator, I am refused access to customer-only endpoints and vice versa, so that roles are enforced | Must | 0.5 |
| S-05 | As a customer, I can browse a paginated product catalogue so that I can see what is available | Must | 1.0 |
| S-06 | As a developer, CI runs the full test suite on every push so that regressions are caught | Must | 0.5 |

Committed: 4.5 ideal days. First-iteration velocity is a guess.

#### Task breakdown

| Story | Tasks |
|---|---|
| S-01 | Reconcile the DDL fragments from the four design specs into one migration set · add Flyway · write `V1__initial_schema.sql` · Testcontainers integration test asserting migration applies to an empty database |
| S-02 | Failing test for registration · `Customer` entity · BCrypt encoder · validation on the request · duplicate-email rejection test |
| S-03 | Failing test for sign-in · JWT library chosen and the Jackson 3.x clash resolved · token service · authentication filter · expired-token test · tampered-signature test |
| S-04 | Failing test for a customer hitting an admin endpoint · role enum · method-level authorization · test for both directions |
| S-05 | Failing test for the catalogue endpoint · `Product` entity · repository with pagination · import a small product fixture · controller · OpenAPI annotation |
| S-06 | GitHub Actions workflow · PostgreSQL service container · `mvn verify` · branch protection on a red build |

#### Exit criteria

- an empty PostgreSQL instance reaches the current schema via migrations alone
- a customer can register, sign in, and list products
- an administrator cannot reach customer endpoints and the reverse
- CI is green and the suite runs on push
- tagged `iteration-01`

---

## Backlog — prioritised, not yet scheduled

### Catalogue and interactions

| ID | Story | Priority | Est |
|---|---|---|---|
| S-07 | As a developer, I can import 4,982 products and 2,000 customers from the research dataset so that the system holds real data | Must | 1.5 |
| S-08 | As a customer, my views, likes, wishlist additions and purchases are recorded so that recommendations can use them | Must | 1.0 |
| S-09 | As a customer, I can add and remove products from a wishlist | Should | 0.5 |
| S-10 | As a developer, a committed synthetic fixture dataset lets tests and CI run without Kaggle credentials | Must | 0.5 |

### ML service

| ID | Story | Priority | Est |
|---|---|---|---|
| S-11 | As a developer, the FastAPI service exposes product embeddings so that visual retrieval is possible | Must | 1.0 |
| S-12 | As a developer, the FastAPI service returns visually similar products for a profile vector | Must | 1.0 |
| S-13 | As a developer, the FastAPI service returns BPR candidates for a customer | Must | 1.0 |
| S-14 | As a developer, BPR factors and index artifacts are persisted and loaded at startup rather than retrained per run | Must | 1.0 |
| S-15 | As a developer, retrieval sits behind an interface with brute-force and FAISS implementations selected by configuration | Must | 1.0 |

### Recommendation pipeline

| ID | Story | Priority | Est |
|---|---|---|---|
| S-16 | As a customer, I receive ten recommended products so that the system delivers its core value | Must | 1.0 |
| S-17 | As a developer, candidates from several sources are merged with provenance preserved | Must | 1.0 |
| S-18 | As a developer, incomparable per-source scores are fused by weighted reciprocal rank fusion and rescaled to a common range | Must | 1.5 |
| S-19 | As a customer, I still receive recommendations when a source times out or fails, and the response says it was degraded | Must | 1.0 |
| S-20 | As a new customer with no history, I receive recommendations from sources that do not need a profile | Must | 0.5 |

### Policy engine

| ID | Story | Priority | Est |
|---|---|---|---|
| S-21 | As a developer, policies are stored as JSON validated against a fixed schema so that invalid rules cannot be saved | Must | 1.5 |
| S-22 | As a developer, candidate-scope policies are evaluated in a hard pass then a soft pass so that exclusions always win | Must | 2.0 |
| S-23 | As a developer, policy evaluation is deterministic under shuffled input order | Must | 1.0 |
| S-24 | As an administrator, I can create, edit, enable, disable and prioritise policies through the API | Must | 1.5 |
| S-25 | As an administrator, I can preview a policy's effect on sample users before enabling it | Should | 1.5 |
| S-26 | As a developer, every recommendation records which policies affected it | Must | 1.0 |
| S-27 | As a developer, pre-retrieval policies select which candidate sources are invoked | Must | 1.0 |
| S-28 | As a customer, I do not see more than N products from one category | Should | 1.0 |
| S-29 | As an administrator, I have a screen to manage policies | Should | 2.0 |

### Profiles and ranking

| ID | Story | Priority | Est |
|---|---|---|---|
| S-30 | As a customer, my profile updates incrementally with time decay as I interact | Must | 1.5 |
| S-31 | As a developer, a reconciliation job recomputes profiles from scratch and agrees with the incremental result within epsilon | Must | 1.0 |

### Scheduler

| ID | Story | Priority | Est |
|---|---|---|---|
| S-32 | As an administrator, offline jobs run on a configurable schedule and can be triggered manually | Must | 1.5 |
| S-33 | As a developer, a job does not run until its dependency has succeeded since that job last succeeded | Must | 1.0 |
| S-34 | As a developer, a failed job retries with backoff up to a configured limit | Must | 1.0 |
| S-35 | As a developer, two triggers for one job cannot produce two concurrent runs | Must | 0.5 |
| S-36 | As a developer, a run abandoned by a crashed process is detected and released | Should | 0.5 |
| S-37 | As an administrator, I can see job status and history | Should | 1.0 |

### Explanations

| ID | Story | Priority | Est |
|---|---|---|---|
| S-38 | As a developer, evidence for each recommendation is built from purchase history | Must | 1.0 |
| S-39 | As a customer, I see why a product was recommended | Must | 1.0 |
| S-40 | As a developer, every claim in an explanation is validated against the evidence before it reaches a customer | Must | 2.0 |
| S-41 | As a developer, a failed explanation is regenerated with the violation named, up to three attempts | Must | 1.0 |
| S-42 | As a developer, an explanation that cannot be validated falls back to a deterministic template | Must | 0.5 |
| S-43 | As a developer, explanations are generated asynchronously and cached so they never block a recommendation | Must | 1.0 |
| S-44 | As a developer, validation outcomes are recorded per attempt so adherence can be measured and reported | Should | 0.5 |

### Non-functional and deployment

| ID | Story | Priority | Est |
|---|---|---|---|
| S-45 | As a developer, recommendation latency is measured per pipeline stage and reported against the p95 target | Must | 1.0 |
| S-46 | As a developer, recommendations and explanations are cached | Must | 0.5 |
| S-47 | As a developer, the whole system starts with one Docker Compose command | Must | 1.5 |
| S-48 | As a developer, requests carry a correlation id and decisions are logged in a structured form | Should | 0.5 |
| S-49 | As a developer, API errors return a consistent body with no stack traces | Must | 0.5 |
| S-50 | As a developer, the API is documented via OpenAPI | Must | 0.5 |
| S-51 | As a customer, the interface works on a phone screen | Should | 1.0 |

### Evaluation and reporting

| ID | Story | Priority | Est |
|---|---|---|---|
| S-52 | As a developer, recommendation configurations are compared on Top-10 hit rate, coverage and category variety | Must | 1.5 |
| S-53 | As a developer, brute-force and FAISS retrieval latencies are measured and compared | Should | 0.5 |
| S-54 | As a developer, security controls are verified against a written checklist | Must | 0.5 |

---

## Won't have (this delivery)

Recorded so scope is explicit rather than implied.

Kafka · Redis · multiple service instances · distributed scheduling ·
Kubernetes · cloud deployment · a second image model · advanced policy
simulation · nested policy conditions · richer workflow editing · policy
version rollback · multi-language explanations.

---

## Drop order under time pressure

From `CLAUDE.md` and the approved proposal, in the order they go:

1. S-29 admin policy screen — API remains, screen is minimal
2. S-37 job monitoring screen
3. S-25 policy preview
4. S-51 responsive polish
5. S-36 crash recovery

The policy engine core, orchestration, the scheduler core and the
recommendation pipeline are never dropped. They are the approved
contribution.

---

## Estimate totals

| Group | Ideal days |
|---|---|
| Iteration 1 | 4.5 |
| Catalogue and interactions | 3.5 |
| ML service | 5.0 |
| Recommendation pipeline | 5.0 |
| Policy engine | 12.5 |
| Profiles and ranking | 2.5 |
| Scheduler | 5.5 |
| Explanations | 7.0 |
| Non-functional and deployment | 5.5 |
| Evaluation and reporting | 2.5 |

These are first-pass estimates made before any of the work was done, and they
are indicative rather than a commitment — the policy engine group in
particular came in well under its estimate once its specification had been
written. They are kept because velocity is tracked against them in
`velocity.md`, and because the gap between an estimate and an actual is the
useful signal. They are not summed: a total carries an air of precision that
first-pass estimates do not have, and invites a coverage percentage that would
mean very little.

Ideal days exclude interruption, so the calendar cost is higher — a common
multiplier is 1.5 to 2. That is why the drop order above exists and is agreed
in advance rather than improvised later.
