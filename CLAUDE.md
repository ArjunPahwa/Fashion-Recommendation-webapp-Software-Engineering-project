# Fashion Recommendation Platform — Project Constraints

This file is the authoritative set of constraints for all work in this repository,
including work done by AI coding assistants. It is version-controlled on purpose:
its git history is the prompt-engineering record required by the project brief.

I (the student) own the architecture. AI assistants implement against the design
and constraints stated here. Where this file and a suggestion conflict, this file wins.

---

## 1. Service boundaries (hard rule)

Three processes, one database.

- **Spring Boot** owns all decision logic: authentication, authorization, CRUD,
  the policy engine, recommendation orchestration, ranking, profile management,
  job scheduling, and explanation validation. It is the only service that talks
  to PostgreSQL.
- **FastAPI** is a capability provider only. It returns embeddings, candidate
  lists, scores, and generated text. **It makes no decisions**: no policy
  evaluation, no ranking choices, no fallback selection, no validation verdicts.
  It has no database access.
- **React** talks only to Spring Boot. It never calls FastAPI or Ollama directly.

If a feature seems to need decision logic in FastAPI, the design is wrong.
Move the decision to Spring Boot and have FastAPI return the raw material.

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
├── mlclient/            HTTP client for the FastAPI service (DTOs only)
└── common/              error handling, logging, shared types
```

Rules:
- Each package above has a matching test package under `src/test/java`.
- `policy`, `ranking`, and `orchestration` contain **no Spring annotations on
  the core logic classes** — they are plain Java, constructed with their
  dependencies, so they are unit-testable without a Spring context.
- No cross-package access to another package's internals. Talk through its
  public service interface.
- `mlclient` contains DTOs and HTTP calls only — never business rules.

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
- Scope (TODO — decide before the import increment):
  - products imported: ~4,982 (catalogue from the research pipeline)
  - customers imported: TODO (research pipeline has 350,520 — cut hard for the app)
  - visual model shipped: TODO (research results favour ViT-B/16 over ResNet-18)

## 7. Non-functional targets

- p95 recommendation latency under 500 ms with a warm cache, measured per
  pipeline stage and reported with the method used.
- Expensive work is offline: embeddings, index build, BPR training. A request
  only retrieves candidates, applies policies, and ranks.
- Explanations are generated asynchronously and cached. They never block a
  recommendation response.
- Graceful degradation: if the ML service or the LLM is unavailable, the system
  still returns recommendations via configured fallbacks, and says so in the
  response metadata.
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
- Do not add dependencies without being asked.
- Do not write code that violates section 1 or section 3, even if asked to in
  passing — point out the conflict instead.
- Never commit secrets, dataset files, model weights, or generated artifacts.

## 10. Open decisions (TODO)

- [ ] Customer import count
- [ ] Visual model shipped (ResNet-18 vs ViT-B/16, with justification)
- [ ] FAISS retained or dropped (brute force over ~5k products is already fast)
- [ ] Customer profiles: stored in Postgres with incremental decay, or
      recomputed per request
- [ ] Migration tool: Flyway or Liquibase
- [ ] Dependencies still to add: validation, JWT library, migration tool,
      Testcontainers
- [ ] Java version: 17 works for Boot 4.2, but 21 is the recommended LTS and
      Java 17 is expected to be deprecated in later 4.x releases
