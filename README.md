# Fashion Recommendation Platform

A policy-governed fashion recommender, built as an assessed software
engineering project. Spring Boot makes every decision. A React frontend talks
only to Spring Boot. A local LLM (Ollama) supplies explanation text, and a
validator in Spring Boot checks that text against the evidence before anyone
sees it.

The architecture and its constraints are in [`CLAUDE.md`](CLAUDE.md). The
approved proposal is the specification it answers to.

## What it does

- **Recommendations** come from three candidate sources:
  - `POPULARITY`, based on purchase counts;
  - `VISUAL`, which compares the customer's profile vector with ViT-B/16 product embeddings by brute force;
  - `BPR`, which serves lists precomputed by the research pipeline.

  The sources are fused by weighted reciprocal rank, then passed through the policy engine and ranked. The response says which sources contributed and which policies fired.
- **The policy engine** evaluates rules held as structured JSON against a fixed schema, so no rule can execute code.
  - Hard rules exclude a product, and always override soft rules, which adjust its score.
  - A post-ranking phase caps how many products from one category reach the output.
  - Evaluation is deterministic, and an administrator can enable or disable each policy.
- **Customer profiles** are a time-decayed, weighted mean of the embeddings a customer has interacted with. They are updated on each interaction, and a scheduled job recomputes them.
- **The scheduler** runs three jobs: catalogue import, customer import and profile reconciliation.
  - Each run moves through a ten-state machine.
  - It handles dependencies, retries with backoff and timeouts.
  - Duplicate runs are prevented in the database.
  - Runs orphaned by a crash are recovered through heartbeats.
- **Explanations** are generated asynchronously and never delay a recommendation.
  - The model never writes a number. It writes placeholders such as `{colour_group.count}`, eight rules check them against the customer's purchase evidence, and only then does Spring Boot fill in the counts and values.
  - A rejected explanation is retried up to three attempts. After that, or whenever the model is unreachable, the response falls back to a template and says so.
- **Security** uses JWT authentication with BCrypt password hashing and two roles, `CUSTOMER` and `ADMIN`. Every policy, job and import endpoint is admin-only.

## Measured performance

From [`docs/measurements.md`](docs/measurements.md). The method, conditions
and caveats are there; the headline figures are these:

| | p50 | p95 | p99 |
|---|---:|---:|---:|
| `GET /api/recommendations`, 20 products, three policies enabled | 9.8 ms | 15.1 ms | 22.3 ms |
| The same, no policies | 8.5 ms | 12.4 ms | 13.8 ms |

Conditions:

- 1,000 measured requests after 200 discarded warm-up requests;
- the real catalogue of 4,982 products and 2,000 customers;
- one laptop (Intel i7-13620H) on AC power.

The target is a p95 under 500 ms. The policy stages themselves take
hundredths of a millisecond. Explanation latency and validation rates are
**not yet measured**, and the values that depend on them are marked
provisional (`docs/measurements.md` section 4).

## Running it

Requirements: Java 21, Docker, Node 18 or later (for Vite 5). Ollama is optional; without
it, explanations fall back to templates.

### 1. Data

The H&M dataset is licensed for non-commercial academic use. **No data,
images, embeddings or model weights are in this repository.** The application
reads small artifacts built from the raw dataset and the research pipeline's
output:

```bash
python3 scripts/build_fixtures.py ~/path/to/HnM/data/raw
```

That writes `data/artifacts/`, which is gitignored. Tests and CI do not need
it: the tests write small synthetic fixtures of their own, in code, to
`target/test-fixtures`.

### 2. Configuration

```bash
cp .env.example .env
```

Set `JWT_SECRET`, which has no default, deliberately: a missing signing key
stops startup rather than leaving a weak one in place. Optional settings:

- `ADMIN_EMAIL` and `ADMIN_PASSWORD` seed the first administrator.
- `DEMO_EMAIL` and `DEMO_PASSWORD` give the first imported customer a usable sign-in. Every other imported customer has an unusable password hash.
- `OLLAMA_URL`, `OLLAMA_MODEL` (default `qwen2.5:3b`) and `OLLAMA_SEED` configure the explanation model.
- `CATALOG_IMAGES` points at the product photographs. Without it, the frontend draws placeholders.

### 3. Start

```bash
docker compose up -d
```

```bash
./scripts/dev.sh
```

```bash
npm --prefix frontend install && npm --prefix frontend run dev
```

1. `docker compose up -d` starts PostgreSQL 16.
2. `./scripts/dev.sh` starts Spring Boot on port 8080 and applies the Flyway migrations. Its log goes to `target/last-run.log`.
3. The frontend runs on port 5173 and proxies `/api` to 8080.

Sign in as the administrator and import the catalogue, then the customers.
Do this from the **Jobs** tab (the "Import catalogue" and "Import customers"
buttons), through `POST /api/admin/catalog/import` and
`POST /api/admin/customers/import`, or by triggering the `CATALOGUE_IMPORT`
and `CUSTOMER_IMPORT` jobs. The Jobs tab also enables and disables jobs,
edits their schedules, runs them and shows their run history. The Policies
tab creates and edits policies, with the rule written as JSON and checked by
the backend's validator.

A customer creates an account from the sign-in page and is then shown one
product from each product group to pick from, so that their first
recommendations already have a profile behind them. The product cards in
Recommendations, Catalogue and Wishlist let them like a product and add it to
or remove it from their wishlist. A card's picture opens the product's page,
which records a view. Preferences records a colour and a product group.

**Limitations of the frontend:**
- **It cannot produce `PURCHASE`.** There is no checkout. `LIKE`, `WISHLIST`
  and `VIEW` are all recorded; imported customers' histories contain all four
  kinds.
- **It does not show explanations yet.** The author has disabled them in the
  frontend for now: on this machine the model runs on the CPU, and 20
  explanations were still pending after three minutes. The API
  (`GET /api/recommendations/explanations`) is unchanged.
- **Likes are remembered only for the session.** The API records a like but
  has no endpoint that reads likes back. After a reload, a liked product
  offers "Like" again, and liking it again records a second interaction.

### 4. Tests

```bash
./scripts/t.sh
```

```bash
./scripts/f.sh
```

The Java suite (482 tests) runs against a real PostgreSQL in Testcontainers,
not H2, and needs no live model. The frontend suite (93 tests) uses Vitest. Each writes
its full output to `target/`. CI runs both on every push, as separate jobs,
and also checks that the frontend builds.

The measurement harness is excluded from the suite. Run it on AC power:

```bash
./scripts/measure.sh latency
```

## Repository layout

```
src/main/java/com/example/softwareproject/
  security/  catalog/  customer/      authentication, catalogue, customers, profiles
  policy/                             the policy engine
  orchestration/                      sources, fusion, the recommendation pipeline
  explanation/                        evidence, validator, retry, templates, Ollama client
  scheduling/                         jobs, state machine, dependencies, retries
frontend/                             React: catalogue, recommendations, policy and job admin
scripts/                              dev, test, fixture and measurement scripts
docs/design/                          one design per subsystem, amended as built
docs/ai-log/                          one log per increment: decisions, prompts, verification
docs/defect-log.md                    every defect found, how, and what it taught
docs/measurements.md                  every reported number, with its conditions
```

## How it was built

The project ran in increments, each on its own branch and merged by pull
request. Tests were written and committed failing before the implementation.
The commit history shows that order, and
[`docs/ai-log/`](docs/ai-log/) records where it did not hold.

An AI coding assistant implemented against designs and constraints the author
set. The author made every design decision, and each increment log records
which decisions were the author's and which the assistant made unasked.

## Known gaps

- **Explanation measurement.** The validation rates and the generation-time distribution are deferred until a GPU is available.
- **Explanations in the frontend.** The frontend does not display explanations yet; the API serves them.
- **OpenAPI documentation**, required by `CLAUDE.md` section 7, is not yet generated.
- **Scheduler.** It has no cancel endpoint and no warning for a job blocked too long.
- **Defect 14.** The administrator seeder checks whether any administrator exists, rather than the configured one. It is logged and deliberately left open.
