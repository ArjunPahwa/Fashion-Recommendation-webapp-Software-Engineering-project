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

**Results: pending a rerun on AC power.** The runs taken on 2026-12-10 are
discarded. The second pair ran with the laptop on battery and in the
`power-saver` profile, with the cores clocked at 400 to 800 MHz, and came out
about four times slower than a run an hour earlier. Nothing recorded the power
state of that earlier run, so it cannot be vouched for either, and it had
another flaw: the model was reachable and generating while the HTTP figures
were taken, which `ba7f9f9` fixed. `measure.sh` now refuses to run on
battery or in `power-saver`, and records the power state with every result.

## 3. Scheduler job run times

`./scripts/measure.sh jobs`

- Each job's `run()` is called directly, in dependency order: catalogue import, customer import, reconciliation.
- 10 rounds are run. Round 1 includes JVM warm-up and is kept, because a real run also starts cold.
- These times exclude the scheduler's own overhead (claiming a run, heartbeats, state transitions), which is milliseconds.

**Results: pending a rerun on AC power.** These are the same discarded runs
as in section 2: the power state of the 2026-12-10 runs was not recorded.

**What this means for `max_duration_ms`.** The seeded limits (5, 10 and 10
minutes) stay provisional until the rerun. With 10 runs, the nearest-rank p95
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
- **Per-source timeouts.** The orchestrator calls its sources in process, so no source timeout triggered and none was measured. CLAUDE.md section 1 records why there is no network boundary.
