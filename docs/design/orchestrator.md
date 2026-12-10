# Recommendation Orchestrator — Design Specification

Status: design, pre-implementation. Authored before any code.

Package: `com.example.softwareproject.orchestration`

Companion to `policy-engine.md`. The orchestrator decides *which* candidates
exist and what their comparable base score is; the policy engine decides which
survive and how they are adjusted.

---

## 1. Responsibility boundary

The orchestrator:

1. resolves which candidate sources to invoke, honouring `PRE_RETRIEVAL` policies
2. invokes them concurrently, under per-source and total time budgets
3. merges and de-duplicates results, preserving provenance
4. fuses the incomparable per-source scores into one comparable base score
5. hands the candidate set to the policy engine's candidate phase
6. records a workflow run for diagnosis

It does **not** exclude candidates on business grounds, adjust scores by rule,
or apply diversity. Those are policy concerns. The orchestrator's only
"decisions" are which sources to call and how to degrade when one fails.

---

## 2. Candidate sources

Amended 2026-12-08. This section originally had four sources, two of them
served by a FastAPI service. Three are built and there is no such service;
the reasons are in `CLAUDE.md` section 1 and `delivery-plan.md` section 9.

| Source | Served by | Returns | Requires | Built |
|---|---|---|---|---|
| `POPULARITY` | Postgres, `product.purchase_count` | the most purchased products in the catalogue | nothing | yes |
| `VISUAL` | in-memory embeddings, brute-force scan | nearest neighbours to the customer's profile vector | a profile | yes |
| `BPR` | Postgres, `bpr_candidate` | the model's precomputed list for this customer | the customer present in the trained model | yes |
| `CATEGORY` | Postgres | popular products within the customer's top product groups | at least one interaction | no — designed, not built |

`POPULARITY` remains the degradation floor and depends on nothing but the
database. It is the only source that cannot be empty for a working system.

**Pool size is 50 per source**, so three sources offer up to 150 candidates
before de-duplication for a list of ten. Enough headroom that hard exclusions
cannot empty the result.

**`BPR` returns at most 10**, because the research pipeline wrote the top ten
per customer. The asymmetry is real and left in place: a source with a short
list simply contributes fewer candidates, and a heavy exclusion policy can
empty it entirely, which exercises the empty-source path with a genuine cause.

**`POPULARITY` does not filter unavailable products**, although this document
originally said "available items". Proposal section 5.1 names "never
recommend an unavailable item" as a hard *constraint* — a policy. A source
that filtered would move that decision out of the engine and make it
unchangeable without a deployment, so the filter was removed and
`popularityDoesNotFilterUnavailable` asserts its absence. The consequence is
that a deployment must carry a hard policy excluding unavailable products;
that policy is seeded, not assumed.

**There is no network boundary between the orchestrator and its sources.**
Every source is an in-process call. The timeouts and partial-failure
behaviour in section 5 are specified and implemented, but a timeout now
guards a slow query or a slow scan rather than an unreachable service. This
is a genuine reduction in what the failure paths are exposed to, and is
stated rather than glossed.

---

## 3. Score fusion (the hard part)

### 3.1 The problem

The sources return scores on incomparable scales:

| Source | Score | Range | Observed |
|---|---|---|---|
| `VISUAL` | cosine similarity of L2-normalised embeddings | −1 to 1, clustered high | computed per request |
| `BPR` | dot product of latent factor vectors | unbounded, arbitrary scale | 2.77 at rank 1 in the pipeline's output |
| `POPULARITY` | global purchase count | heavy-tailed integer, much larger | up to the tens of thousands |

The observed column is not illustrative. The pipeline's own files show a BPR
score of 2.77 beside a visual score of 0.71 for the same rank-1 position,
which is the argument for rank fusion made by the data rather than by
assertion.

Summing or averaging these is meaningless. A BPR score of 4.2 and a cosine
similarity of 0.83 cannot be compared, and popularity counts in the thousands
would dominate any weighted sum.

### 3.2 Rejected approaches

**Min-max normalisation per source per request.** Sensitive to a single
outlier, and the scale shifts between requests, so the same product can get a
different normalised score depending on what else was retrieved. Not
reproducible.

**Z-score per source.** Assumes an approximately normal distribution.
Popularity counts are heavy-tailed, so this distorts them badly.

**Raw weighted sum.** Requires per-source scale knowledge that changes every
time a model is retrained. Unmaintainable.

### 3.3 Chosen approach — weighted reciprocal rank fusion

Use each source's **rank**, not its score. Rank is the one thing all four
sources produce on the same scale.

```
fused(product) = Σ over sources s containing product:  w(s) / (k + rank(s, product))
```

- `rank` is 1-based within that source's returned list
- `k` is a damping constant, default 60 (the conventional value; it reduces the
  dominance of rank 1 and makes the curve gentler)
- `w(s)` is a configurable per-source weight, default 1.0

Properties that matter here: it is scale-free, so a model retrain cannot break
it; it is robust to outlier scores; a product found by several sources scores
higher than one found by a single source, which is the behaviour wanted; and it
is fully deterministic given the same per-source lists.

The cost is that it discards score magnitude — a cosine similarity of 0.99 and
0.75 both at rank 1 fuse identically. That is accepted, and stated in the
report as a trade-off rather than an oversight. The research results give no
evidence that visual similarity magnitude is well calibrated anyway.

### 3.4 Rescaling before policy adjustment

**This is the integration bug to avoid.** RRF scores are small: a rank-1 hit
with `k = 60` and `w = 1.0` contributes `1/61 ≈ 0.0164`. A `BOOST` of 0.20 from
the policy engine would be more than ten times the entire base score, so every
soft policy would completely dominate retrieval.

So the fused score is rescaled to `[0, 1]` over the candidate set before the
candidate set is handed to the policy engine:

```
base(product) = (fused(product) - min_fused) / (max_fused - min_fused)
if max_fused == min_fused:  base(product) = 0.5 for all   # degenerate case
```

After this, base scores and policy adjustments live on the same scale, and
`ADJUSTMENT_CAP` has an interpretable meaning: a cap of 0.5 means policy can
move a candidate across at most half the retrieved score range.

The degenerate branch is not hypothetical — it happens whenever exactly one
candidate is retrieved, or when every candidate was found by one source at
consecutive ranks.

---

## 4. Provenance

Every candidate carries the full list of sources that produced it.

```
Candidate {
  productId      String
  provenance     List<SourceHit>     // sorted by source enum order
  fusedScore      double
  baseScore       double             // after rescaling
  finalScore      double             // after policy adjustment
}
SourceHit { source, rank, rawScore }
```

### 4.1 Resolving policy conditions against multi-source candidates

A candidate found by both `VISUAL` and `BPR` needs defined semantics for the
`candidate.*` fields. Stated explicitly, because tests assert it:

| Field | Resolution |
|---|---|
| `candidate.source` with `EQ` | True if **any** source in provenance equals the value |
| `candidate.source` with `IN` | True if **any** source in provenance is in the list |
| `candidate.source` with `NEQ` / `NOT_IN` | True only if **no** source matches — the negation of the above |
| `candidate.source_rank` | The **best** (numerically lowest) rank across provenance |
| `candidate.source_score` | The raw score of the source giving the best rank |

The `NEQ` rule is the one that surprises people: "source is not BPR" must be
false for a candidate that BPR also found, even if visual found it first.

---

## 5. Execution and time budgets

Sources are invoked concurrently on virtual threads (Java 21). Each gets its
own timeout; the whole fan-out gets a total budget.

```
budget:
  perSource:  VISUAL 150ms, BPR 150ms, CATEGORY 80ms, POPULARITY 80ms
  total:      250ms
```

These are starting values to be replaced by measurements, consistent with the
p95 under 500 ms target. Indicative allocation of that budget:

| Stage | Target |
|---|---|
| Auth, request validation | 10 ms |
| Profile load | 15 ms |
| Source fan-out (concurrent) | 250 ms |
| Merge, dedupe, fuse, rescale | 15 ms |
| Policy evaluation | 40 ms |
| Rank, diversity cap | 15 ms |
| Response assembly | 15 ms |
| Headroom | 140 ms |

Explanations are excluded: they are asynchronous and cached, and never on this
path.

The measured per-stage figures, and the cost of the policy engine as the
difference between a run with policies and one without, are in
`docs/measurements.md` section 2. This table remains the allocation, not the
measurement.

### 5.0 Values as built (defect 22)

Settled on 2026-12-10, by the author's rule: ten times the slowest source's
measured maximum, rounded up to ten milliseconds, for every source. VISUAL's
maximum was 13.3 ms (`docs/measurements.md` section 2), so every source gets
**140 ms**. The retrieval budget is **150 ms**: the sources run concurrently,
so it only needs to exceed one source's limit. Configured as
`app.recommendation.source-timeout-ms` and `retrieval-budget-ms`. There is
no CATEGORY source.

A source that fails or times out is listed in `sourcesFailed` in the
response, and the reason is `SOURCE_FAILED`. Until defect 22 was fixed, none
of this section existed in the code, although four documents said it did.

### 5.1 Failure handling

A source that times out, throws, or returns an empty list is **not an error**.
It is recorded and omitted from fusion.

```
invoke all enabled sources concurrently
for each source:
    on success  → record (source, count, latency)
    on timeout  → record (source, TIMEOUT, latency); omit
    on error    → record (source, ERROR, message, latency); omit
    on empty    → record (source, EMPTY, latency); omit

if no source produced candidates:
    invoke POPULARITY directly, bypassing the configured source set
    mark the response degraded = true, reason = ALL_SOURCES_FAILED

if POPULARITY also fails:
    return an empty list with degraded = true, reason = NO_CANDIDATES
    this is a 200 response with empty content, not a 500
```

An empty recommendation list is a legitimate outcome of a correctly working
system under failure. Returning 500 would make a degraded recommender look like
a broken service, and would hide the actual cause.

### 5.2 Degradation visible in the response

```json
{
  "recommendations": [ ... ],
  "meta": {
    "degraded": true,
    "reason": "SOURCE_UNAVAILABLE",
    "sourcesUsed": ["CATEGORY", "POPULARITY"],
    "sourcesFailed": [{ "source": "VISUAL", "outcome": "TIMEOUT" }]
  }
}
```

Silent degradation is a defect. If the system returns worse recommendations
than it should, the response says so.

---

## 6. Cold start

Handled entirely by configuration, not by a branch in the orchestrator:

- a `PRE_RETRIEVAL` policy matching `user.interaction_count EQ 0` disables
  `VISUAL` and `BPR`
- a second matching `user.interaction_count LT 3` disables `BPR` alone, since
  BPR latent factors are unreliable with almost no signal

The orchestrator contains no `if (isNewUser)`. A new customer is just a
customer whose policies resolved to a smaller source set. This is what makes
the behaviour configurable rather than hard-coded, and it is the strongest
single demonstration of the policy engine's point.

---

## 7. Workflow run record

```sql
CREATE TABLE workflow_run (
  id              UUID PRIMARY KEY,
  customer_id     TEXT        NOT NULL,
  request_type    TEXT        NOT NULL,
  started_at      TIMESTAMPTZ NOT NULL,
  total_ms        INT         NOT NULL,
  degraded        BOOLEAN     NOT NULL,
  reason          TEXT,
  sources_enabled TEXT[]      NOT NULL,
  sources_used    TEXT[]      NOT NULL,
  candidate_count INT         NOT NULL
);

CREATE TABLE workflow_source_result (
  run_id      UUID REFERENCES workflow_run(id),
  source      TEXT NOT NULL,
  outcome     TEXT NOT NULL,   -- OK | TIMEOUT | ERROR | EMPTY | SKIPPED
  item_count  INT,
  latency_ms  INT,
  message     TEXT
);
```

Written asynchronously so recording never adds to request latency. If the write
fails, the request still succeeds — diagnosis must not be able to break serving.

---

## 8. Required tests

| Area | Case | Expected |
|---|---|---|
| Fusion | Product at rank 1 in two sources vs rank 1 in one | Two-source product scores higher |
| Fusion | Same per-source lists, 100 runs | Identical fused scores, bit-for-bit |
| Fusion | Source lists supplied in different order | Identical fused scores |
| Fusion | BPR raw scores scaled by 1000 | Fused scores unchanged (rank-based) |
| Rescale | Single candidate retrieved | Base score 0.5, no division by zero |
| Rescale | All candidates have equal fused score | All base 0.5 |
| Rescale | Normal spread | Min maps to 0.0, max to 1.0 |
| Dedupe | Same product from VISUAL and BPR | One candidate, provenance length 2 |
| Provenance | `candidate.source NEQ BPR` on a visual+BPR candidate | False |
| Provenance | `candidate.source EQ VISUAL` on a visual+BPR candidate | True |
| Provenance | `source_rank` where visual rank 5, BPR rank 2 | Resolves to 2 |
| Timeout | VISUAL exceeds its per-source timeout | Omitted, recorded, others still fuse |
| Timeout | Total budget exceeded with two sources pending | Returns what completed, records the rest |
| Failure | Every source throws | Falls back to POPULARITY, degraded true |
| Failure | Every source and POPULARITY fail | Empty list, 200, reason NO_CANDIDATES |
| Failure | Source returns empty list | Treated as EMPTY, not an error |
| Cold start | Customer with zero interactions | VISUAL and BPR skipped by policy, recorded SKIPPED |
| Cold start | Customer with two interactions | BPR skipped, VISUAL used |
| Concurrency | Four sources, each 100 ms | Total fan-out well under 400 ms |
| Recording | Workflow write throws | Request still returns successfully |
| Boundary | A source returns more items than requested | Truncated at the configured limit |
| Boundary | A source returns an unknown product id | Dropped, recorded as a data warning |

---

## 9. Open values

| Value | Needs |
|---|---|
| `k` in RRF | 60 is conventional; worth a sensitivity check against the offline evaluation |
| Per-source weights `w(s)` | Tune against Top-10 hit rate on the validation split, not guessed |
| Per-source and total timeouts | Settled 2026-12-10, section 5.2 |
| Candidates requested per source | Start at 50; needs to be large enough that hard exclusions cannot empty the set |

The last one is a real risk: if each source returns 10 and a hard policy
excludes already-purchased items, a heavy buyer can end up with nothing. Over-
retrieve and let the policy engine cut.
