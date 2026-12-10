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

**Results.** 2026-12-10, 14:28, commit `13316c6`, on AC power with the
`performance` profile. The CPU governor reads `powersave`, which is how the
`intel_pstate` driver names its only active governor. The power profile, not
the governor's name, decides the clock. Each condition ran once, in its own
JVM: 200 warm-up requests, then 1,000 measured.

| Stage | 3 policies: p50 ms | p95 ms | p99 ms | No policies: p50 ms | p95 ms | p99 ms |
|---|---:|---:|---:|---:|---:|---:|
| Customer context and enabled policies | 1.842 | 2.794 | 3.796 | 1.722 | 2.672 | 3.430 |
| Source selection | 0.013 | 0.028 | 0.045 | 0.012 | 0.027 | 0.044 |
| Retrieval: `POPULARITY` | 0.354 | 0.796 | 1.021 | 0.362 | 0.764 | 1.045 |
| Retrieval: `VISUAL` (brute-force scan) | 2.915 | 4.861 | 5.158 | 2.952 | 4.061 | 5.044 |
| Retrieval: `BPR` | 0.175 | 0.382 | 0.503 | 0.165 | 0.354 | 0.519 |
| Fusion | 0.050 | 0.074 | 0.101 | 0.049 | 0.072 | 0.089 |
| Candidate building | 1.259 | 2.115 | 2.915 | 1.251 | 2.007 | 2.890 |
| Candidate policy evaluation | 0.027 | 0.048 | 0.067 | 0.008 | 0.020 | 0.031 |
| Post-ranking (cap) | 0.020 | 0.035 | 0.055 | 0.013 | 0.025 | 0.032 |
| **Orchestrator total** | **6.729** | **10.291** | **12.463** | **6.604** | **9.714** | **12.090** |
| **Whole HTTP request** | **9.769** | **15.116** | **22.286** | **8.482** | **12.406** | **13.805** |

Stage percentiles do not add up to the total's percentile, because each one
comes from its own distribution.

**These figures predate concurrent retrieval.** They were measured at
`13316c6`, when the sources ran one after another. Since defect 22 was fixed,
the sources run concurrently on virtual threads, each within a time limit. A
rerun on the current commit is owed before these numbers describe the code
as it stands. The expected direction is a retrieval stage close to the
slowest single source rather than the sum of all three, but that is an
expectation, not a measurement.

**Against the target.** With policies enabled, the whole request's p95 is
15.1 ms, about 3% of the 500 ms budget. The sources run one after another,
not concurrently. At this catalogue size, running them concurrently would save
under 1 ms.

**The policy engine's cost.** The two policy stages, measured directly, take
0.047 ms together at the median with three policies, against 0.021 ms with
none: 0.026 ms of difference. Summing the two stages' p95 figures gives a
difference of about 0.04 ms; summed percentiles are only indicative. The request-level differences are
larger: 0.1 ms in the orchestrator and 1.3 ms over HTTP at p50. The policy
stages cannot account for them, since they differ by hundredths of a
millisecond. These figures come from one run per condition, so how much a
repeat run varies is not measured, and those differences are read as noise
rather than as the engine's cost. The finding is that the engine costs
hundredths of a millisecond per request with three policies. A larger policy
set was not measured.

**`VISUAL` against increment 4.** The 2.29 ms in increment 4 was the
scan alone. This figure, 2.92 ms at the median, also includes reading the
profile vector and building the result list. The two measurements are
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

**Not covered: a first import.** The harness imports the data before the
first round, so all ten runs of each import job are re-imports into a database
that already holds every row. A first import into an empty database, which
inserts rows rather than matching existing ones, was not measured.

**What this means for `max_duration_ms`.** The seeded limits (5, 10 and 10
minutes) are about 820, 180 and 32 times the observed maximum. They would
catch a hung job, but only after waiting minutes longer than any real run
takes. The author set them as ten times the observed maximum, rounded up to a whole
minute: 1, 1 and 4 minutes (migration V6). The margin covers what the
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
