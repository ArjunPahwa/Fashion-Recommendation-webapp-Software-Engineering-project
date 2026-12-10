# Measurements

The numbers this project reports, with the conditions they were taken under.
Design documents cite this file rather than restating figures, so there is
one place a number can be wrong.

Every figure here comes from `scripts/measure.sh`, which runs
`MeasurementHarness` (`src/test/java/com/example/softwareproject/measurement/`).
Raw results land in `target/measurements/` and are not committed, because they
hold dataset identifiers and generated text. Re-running the script reproduces
them.

## 1. Conditions common to every part

| | |
|---|---|
| Machine | Laptop, 13th Gen Intel Core i7-13620H, 16 logical cores, 15 GiB RAM, no usable GPU (the NVIDIA driver is not loaded, so Ollama runs on the CPU) |
| OS | Linux 7.0.0-44-generic |
| JVM | OpenJDK 25.0.5.1, running the project's Java 21 build |
| Database | PostgreSQL 16 in the Testcontainers container the integration tests use, on the same machine |
| Data | The real imported artifacts: 4,982 products with 768-dimensional ViT-B/16 vectors, 2,000 customers, 53,509 interactions. Not test fixtures |
| Commit | Recorded per run; the commit is given in each section |
| Statistic | Percentiles are nearest-rank: the smallest observed value with at least p% of the sample at or below it. No means are reported |

`measure.sh` refuses to run on battery power or in the `power-saver`
profile, and records the power state beside each result.

Each part runs in its own JVM, so one part's warm-up or load does not affect
another's. The model cannot generate during a latency run: see section 2. The machine was otherwise in ordinary desktop use, not isolated.
That is a threat to the tails: a p99 on a laptop with a browser open is an
upper estimate, not a floor.

## 2. Recommendation latency

`./scripts/measure.sh latency`

- 200 warm-up requests are discarded, then 1,000 are measured.
- The JVM is warm: the warm-up runs the same code paths that are then measured.
- Requests cycle through the imported customers in source-id order, so 1,000 distinct customers each get one measured request.
- `limit=20`, which is what the frontend asks for.
- Three policies are enabled, so the policy stages do real work: a hard exclusion of already-purchased products, a soft boost, and a post-ranking cap of three per product group.
- The product vectors are in memory, as they are in service.

The orchestrator times its own stages (`Recommendations.stageNanos`), so these
are timings of the code a request runs, not of a copy in the harness. The HTTP
figure goes through MockMvc, which covers the security filter chain, JWT
verification, request validation, product lookup, the explanation-status
lookup and JSON serialisation. It does not include a network socket. During
latency runs the explanation client points at a port that refuses at once, so
the model never generates on the same CPU.

Two runs measure the policy engine's cost:

- with the three policies above (`./scripts/measure.sh latency`);
- with none (`MEASURE_POLICIES=none ./scripts/measure.sh latency`).

The engine's cost is the difference between these two measured runs.

**Results.** 2026-12-10, 15:25, commit `d789f58`: concurrent retrieval with
time limits, after defect 22. On AC power with the `performance` profile.
The CPU governor reads `powersave`, which is how the `intel_pstate` driver
names its only active governor; the power profile, not the governor's name,
decides the clock. Each condition ran once, in its own JVM: 200 warm-up
requests, then 1,000 measured. The second run's machine record notes
uncommitted changes; those were edits to the increment log, with no code
changed.

| Stage | 3 policies: p50 ms | p95 ms | p99 ms | No policies: p50 ms | p95 ms | p99 ms |
|---|---:|---:|---:|---:|---:|---:|
| Customer context and enabled policies | 2.159 | 3.243 | 3.718 | 1.771 | 3.023 | 3.409 |
| Source selection | 0.015 | 0.028 | 0.045 | 0.012 | 0.024 | 0.040 |
| Retrieval: `POPULARITY` | 0.708 | 1.118 | 1.368 | 0.685 | 1.079 | 1.304 |
| Retrieval: `VISUAL` (brute-force scan) | 3.161 | 5.221 | 5.555 | 2.976 | 5.047 | 5.300 |
| Retrieval: `BPR` | 0.414 | 0.671 | 0.809 | 0.390 | 0.617 | 0.708 |
| Fusion | 0.073 | 0.097 | 0.127 | 0.071 | 0.095 | 0.110 |
| Candidate building | 1.547 | 2.326 | 2.845 | 1.331 | 2.159 | 2.494 |
| Candidate policy evaluation | 0.030 | 0.052 | 0.070 | 0.009 | 0.023 | 0.028 |
| Post-ranking (cap) | 0.024 | 0.041 | 0.054 | 0.013 | 0.025 | 0.037 |
| **Orchestrator total** | **7.366** | **10.037** | **11.189** | **6.614** | **9.284** | **10.646** |
| **Whole HTTP request** | **9.479** | **14.104** | **19.633** | **8.891** | **12.066** | **14.674** |

A retrieval stage now runs from the moment the source is submitted until it
finishes, so the three retrieval rows overlap in time rather than adding up.
Stage percentiles do not add up to the total's percentile in any case,
because each one comes from its own distribution.

**Concurrency bought nothing at this size.** Before defect 22, the sources
ran one after another (commit `13316c6`, the same conditions):

| | Sequential (`13316c6`) p50 / p95 / p99 ms | Concurrent (`d789f58`) p50 / p95 / p99 ms |
|---|---:|---:|
| Orchestrator total, 3 policies | 6.729 / 10.291 / 12.463 | 7.366 / 10.037 / 11.189 |
| Whole HTTP request, 3 policies | 9.769 / 15.116 / 22.286 | 9.479 / 14.104 / 19.633 |

The median is about 0.6 ms worse and the tail slightly better, which is
within what one run per condition can resolve. Each source now pays for a
handoff to a virtual thread: `BPR` and `POPULARITY` roughly doubled, from
0.18 to 0.41 ms and from 0.35 to 0.71 ms at the median. `VISUAL` still
decides the retrieval time. An earlier version of this file predicted that
concurrency would help; that prediction was wrong. The concurrency is kept
because it is what makes the time limits possible: a source can only be
abandoned if it runs on a thread the request is not waiting inside.

**The time limits.** The slowest single retrieval in 2,000 requests took
10.1 ms (`VISUAL`), against the limit of 140 ms, so no source came near it.
The harness does not count failed sources, but a timed-out source would
show a retrieval time of about 140 ms, and none came close.

**Against the target.** With policies enabled, the whole request's p95 is
14.1 ms, about 3% of the 500 ms budget.

**The policy engine's cost.** The two policy stages, measured directly, take
0.054 ms together at the median with three policies, against 0.022 ms with
none: 0.032 ms of difference. The request-level differences are larger, at
0.75 ms in the orchestrator and 0.59 ms over HTTP at the median, and the
context stage alone differs by 0.39 ms although it does the same work in both
runs. With one run per condition those differences are read as noise, not
as the engine's cost. The finding is that three policies cost hundredths of
a millisecond per request. A larger policy set was not measured.

**`VISUAL` against increment 4.** The 2.29 ms in increment 4 was the scan
alone. This figure, 3.16 ms at the median, also includes reading the profile
vector, building the result list and the thread handoff. The two are
consistent.

## 3. Scheduler job run times

`./scripts/measure.sh jobs`

- Each job's `run()` is called directly, in dependency order: catalogue import, customer import, reconciliation.
- 10 rounds are run. Round 1 includes JVM warm-up and is kept, because a real run also starts cold.
- These times exclude the scheduler's own overhead (claiming a run, heartbeats, state transitions), which is milliseconds.

**Results.** 2026-12-10, 14:29, commit `13316c6`, on AC power with the
`performance` profile.

| Job | Items | min ms | p50 ms | max ms | Runs in order (ms) |
|---|---:|---:|---:|---:|---|
| `CATALOGUE_IMPORT` | 4,982 products | 206 | 230 | 365 | 365, 251, 230, 269, 221, 209, 303, 244, 214, 206 |
| `CUSTOMER_IMPORT` | 2,000 customers | 3,047 | 3,121 | 3,381 | 3,381, 3,154, 3,156, 3,127, 3,114, 3,121, 3,322, 3,047, 3,079, 3,071 |
| `PROFILE_RECONCILIATION` | 2,000 profiles | 15,772 | 16,945 | 18,574 | 17,559, 16,601, 16,945, 17,687, 16,566, 17,549, 18,574, 15,947, 15,772, 17,339 |

The first run of each job is a cold start and comes out the slowest for both
imports. Reconciliation's slowest run is the seventh, so its spread is not
explained by warm-up.

**Reconciliation after defect 26.** Remeasured on 2026-12-10 at 15:38, under
the same conditions, with reconciliation committing one customer at a time
under that customer's lock. The machine record names commit `b6b3a98` with
uncommitted changes; those changes are exactly the fix, committed next as
`ea7fddb`.

| Job | Items | min ms | p50 ms | max ms | Runs in order (ms) |
|---|---:|---:|---:|---:|---|
| `PROFILE_RECONCILIATION` | 2,000 profiles | 719 | 812 | 1,507 | 1,507, 1,062, 894, 823, 783, 787, 719, 759, 812, 916 |

That is about 20 times faster at the median, which nobody aimed for. The
likely explanation, not verified with a profiler: in one long transaction,
Hibernate's persistence context kept every customer's loaded interactions,
and each `flush()` checked the whole context, so the cost grew with the
square of the number of customers. Per-customer transactions start each
customer with an empty context. The other two jobs were not changed, and
their figures from this run fall within the ranges above.

**All three jobs after defects 31 and 32.** Remeasured on 2026-12-10 at
15:53, commit `b722017`, under the same conditions, with a clean working
tree. The customer import now recomputes each profile from the database
under the customer's lock, instead of computing it from the file inside the
import transaction.

| Job | Items | min ms | p50 ms | max ms | Runs in order (ms) |
|---|---:|---:|---:|---:|---|
| `CATALOGUE_IMPORT` | 4,982 products | 200 | 218 | 264 | 264, 232, 232, 250, 210, 218, 201, 200, 239, 217 |
| `CUSTOMER_IMPORT` | 2,000 customers | 3,624 | 3,680 | 4,187 | 4,187, 3,684, 3,682, 3,680, 3,749, 3,624, 3,644, 3,655, 3,722, 3,635 |
| `PROFILE_RECONCILIATION` | 2,000 profiles | 714 | 813 | 1,097 | 1,097, 901, 776, 907, 916, 800, 801, 714, 813, 838 |

The customer import is about 0.56 s slower at the median, because its
profiles now cost what reconciliation costs.

**The limits now in force, and the maximum each comes from.** These use the
author's rule: ten times the measured maximum, rounded up to a whole minute.

| Job | Measured maximum | Ten times | Limit | Set by |
|---|---:|---:|---:|---|
| `CATALOGUE_IMPORT` | 264 ms (`b722017`) | 2.6 s | 1 min | V6, still holds |
| `CUSTOMER_IMPORT` | 4,187 ms (`b722017`) | 41.9 s | 1 min | V6, still holds |
| `PROFILE_RECONCILIATION` | 1,097 ms (`b722017`) | 11.0 s | 1 min | V9, was 4 min from 18,574 ms |

The customer import's margin has shrunk from about 18 times its maximum to
about 14 times. A first import into an empty database is still not measured.

**Why reconciliation runs nightly.** The author settled on nightly at 03:00
UTC (migration V10). One run takes 1,097 ms at its measured maximum, so
running more often would cost little. It would also gain little.
Reconciliation corrects divergence from outside the live path: re-imports,
catalogue vector reloads and bugs. Those are infrequent and triggered by an
administrator. It does not correct time decay. With one `now` shared by every
term, decay scales the whole sum by a single factor, which normalisation
removes, so profiles do not go stale with time (CLAUDE.md section 3a). The
live path cannot miss: an interaction and its profile write share one
transaction.

*Corrected in increment 7.* This paragraph first gave decay drift as the
reason, which was wrong.

**Not covered: a first import.** The harness imports the data before the
first round, so all ten runs of each import job are re-imports into a database
that already holds every row. A first import into an empty database, which
inserts rows rather than matching existing ones, was not measured.

**What this means for `max_duration_ms`.** The seeded limits (5, 10 and 10
minutes) are about 820, 180 and 32 times the observed maximum. They would
catch a hung job, but only after waiting minutes longer than any real run
takes. The author set them as ten times the observed maximum, rounded up to a whole
minute: 1, 1 and 4 minutes (migration V6). Reconciliation became 1 minute in V9; see the table above. The margin covers what the
measurement did not, namely a first import into an empty database and a busy
machine. With 10 runs, the nearest-rank p95
and p99 are both the maximum, so ten runs show where the bulk of the run
times lies, not how long the tail is. How to set a limit from them is the
author's decision, recorded in the scheduler design, section 11.5.

## 4. Explanation generation and validation: NOT YET MEASURED

Deferred on 2026-12-10 because no GPU was running: the NVIDIA driver is not
loaded, so Ollama would run on the CPU. The feature is built and tested
against a stubbed model; what is missing is the measurement. Until it is
taken, these two values are **provisional**:

| Value | Current setting | Status | What settles it |
|---|---|---|---|
| Ollama read timeout | 120 s (`OLLAMA_READ_TIMEOUT_MS`) | Provisional starting value, not derived from any distribution | The generation times of the real prompts (`PromptBuilder`, 20 products per batch, then the smaller retry batches) on the machine that serves them. The timeout goes near the observed tail. |
| First-attempt validation rate | Unknown | Not measured | The run below |

The run that settles them is already scripted:

```
./scripts/measure.sh explanations
```

It explains the recommendations of the first 20 imported customers, in
source-id order: 400 explanations. It uses `qwen2.5:3b`, temperature 0 and
seed 42. It reports the first-attempt rate, the after-retry rate and the
template fallback rate together, as well as which rule each rejected attempt
broke and the per-call generation times by batch size. The run's commit and
machine are recorded beside the results.

One exploratory call was made on the CPU before the run was deferred, with
a hand-written prompt rather than `PromptBuilder`'s. Twenty products took
217 s. It is a single sample of a different prompt, so it settles nothing.
It is recorded because it shows the 120 s value has not been checked against
anything.

## 5. Not measured, and why

- **A larger explanation model.** The explanation measurement in section 4 covers `qwen2.5:3b` only. `qwen2.5:7b`, the earlier default, will not be measured: the 3b was already installed, and the author judged the 7b download not worth the time. So there will be no comparison showing whether a stronger model trips the validator less often, and the validator's sensitivity will be shown on one model only.
- **Concurrent load.** Every latency figure is one request at a time. The project runs on one machine for one demonstrator, and CLAUDE.md section 8 rules out multiple instances. Throughput under concurrent users was not measured and is not claimed.
- **Per-source timeouts.** The limits (140 ms per source, 150 ms in all; orchestrator design section 5.0) were derived from the retrieval maxima in section 2. How often they trigger under real conditions has not been measured: in the 1,000 measured requests, no source came near them.
