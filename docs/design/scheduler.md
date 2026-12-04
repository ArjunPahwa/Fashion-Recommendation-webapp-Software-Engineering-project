# Job Scheduler — Design Specification

Status: design, pre-implementation. Authored before any code.

Package: `com.example.softwareproject.scheduling`

Scope is deliberately limited to this project's own offline jobs. This is not a
general-purpose distributed scheduler, and the design does not pretend to be
one — single instance, one database, no coordination protocol.

---

## 1. The jobs

| Job | Does | Depends on |
|---|---|---|
| `EMBEDDING_GENERATION` | Produce ViT-B/16 embeddings for products that have none | — |
| `INDEX_REBUILD` | Rebuild the FAISS index from the embedding set | `EMBEDDING_GENERATION` |
| `BPR_RETRAIN` | Retrain BPR factors from current interactions | — |
| `PROFILE_RECONCILIATION` | Recompute customer profiles from scratch, correcting decay drift | `EMBEDDING_GENERATION` |
| `POPULARITY_REFRESH` | Recompute global and per-group popularity counts | — |

Adding a job is a code change plus a row in `job_definition`. The schedule,
enablement, retry policy and dependency are configuration; the work itself is
not.

---

## 2. States

| State | Meaning | Terminal |
|---|---|---|
| `PENDING` | Accepted, waiting to start | no |
| `BLOCKED` | A dependency has not succeeded since this job last ran | no |
| `RUNNING` | Executing, heartbeat live | no |
| `SUCCEEDED` | Completed | yes |
| `FAILED` | Attempt failed, retries remain | no |
| `FAILED_TERMINAL` | Attempts exhausted | yes |
| `TIMED_OUT` | Exceeded its max duration; treated as a failed attempt | no |
| `ORPHANED` | Was `RUNNING` when the process died; heartbeat went stale | yes |
| `SKIPPED` | A run was already active, or the job is disabled | yes |
| `CANCELLED` | Stopped by an administrator | yes |

### 2.1 Transitions

```
            ┌──────────────── SKIPPED (duplicate / disabled)
            │
  trigger ──┼──> PENDING ──> BLOCKED ──> PENDING        (dependency satisfied)
            │       │
            │       └──> RUNNING ──> SUCCEEDED
            │                 │
            │                 ├──> FAILED ──> PENDING   (attempt < max)
            │                 │         └──> FAILED_TERMINAL
            │                 │
            │                 ├──> TIMED_OUT ──> PENDING / FAILED_TERMINAL
            │                 │
            │                 ├──> ORPHANED             (heartbeat stale)
            │                 └──> CANCELLED
```

No transition out of a terminal state. An administrator "re-running" a failed
job creates a **new run row**; it does not resurrect the old one. This keeps
history truthful — the report can show what actually happened rather than a
mutated final state.

---

## 3. Duplicate-run prevention

Enforced by the database, not by application logic:

```sql
CREATE UNIQUE INDEX job_run_one_active
  ON job_run (job_name)
  WHERE status IN ('PENDING', 'BLOCKED', 'RUNNING');
```

A second trigger for the same job fails its insert on the unique constraint,
and the scheduler converts that into a `SKIPPED` record with
`reason = 'ALREADY_ACTIVE'`.

The reason to push this into the database: an application-level check is a
read followed by a write, and two triggers arriving together can both pass the
read. A partial unique index cannot be raced. This also means the invariant
survives a second application instance, even though the design assumes one.

---

## 4. Dependencies

### 4.1 Satisfaction rule

The naive rule — "the dependency has succeeded at least once" — is wrong. It
lets `INDEX_REBUILD` run against an embedding set that predates newly added
products.

The correct rule:

```
dependency is satisfied if
    dependency.lastSucceededAt is not null
AND dependency.lastSucceededAt > this.lastSucceededAt
```

That is: the dependency must have succeeded **since this job last succeeded**.
If this job has never succeeded, any successful dependency run satisfies it.

A job whose dependency is unsatisfied goes to `BLOCKED`, not `FAILED`. It is
re-evaluated on the next scheduler tick. A job that stays `BLOCKED` beyond a
configured threshold raises a warning — permanently blocked is a configuration
error and should be visible, not silent.

### 4.2 Cycle detection

Dependencies form a DAG. A cycle is rejected at configuration-save time by
depth-first search, not discovered at runtime. Runtime cycle handling would
mean either a deadlock or an arbitrary tie-break, and both are worse than
refusing the configuration.

---

## 5. Crash recovery

A single-instance scheduler still crashes mid-run, and a `RUNNING` row left
behind would block the job forever via the unique index above.

Each running job updates `heartbeat_at` every 10 seconds. On startup, and on
every scheduler tick:

```
for each run where status = 'RUNNING'
                and heartbeat_at < now() - 60 seconds:
    status := 'ORPHANED'
```

`ORPHANED` is terminal and releases the unique index, so the job can be
triggered again. It is a distinct state rather than being folded into `FAILED`
because the cause is different and the report should distinguish "the job
failed" from "the process died while the job was running."

---

## 6. Retries

```
job_definition.max_attempts      default 3
job_definition.backoff_seconds   default 60, doubling per attempt
```

A failed attempt increments `attempt` on the run and schedules the next attempt
at `now() + backoff × 2^(attempt-1)`. When `attempt` reaches `max_attempts`,
the run becomes `FAILED_TERMINAL`.

Retries live on the run, not the definition, so concurrent history stays
readable: one run row carries its attempt count and its failure messages.

---

## 7. Timers

The schedule lives in the database as a cron expression per job, so an
administrator can change it without a redeploy. A `ThreadPoolTaskScheduler`
with registrations built from `job_definition` at startup, re-registered when a
definition changes.

Deliberately not used: Spring's `@Scheduled` annotations, because the schedule
would be compiled in and the configurability requirement would be unmet.

A manual trigger from the admin API creates a run in exactly the same way as a
timer firing. One code path, two entry points — otherwise the manually
triggered path drifts and the two behave differently under failure.

---

## 8. Persistence

```sql
CREATE TABLE job_definition (
  name              TEXT PRIMARY KEY,
  cron_expression   TEXT,
  enabled           BOOLEAN     NOT NULL DEFAULT false,
  depends_on        TEXT        REFERENCES job_definition(name),
  max_attempts      INT         NOT NULL DEFAULT 3,
  backoff_seconds   INT         NOT NULL DEFAULT 60,
  max_duration_ms   INT         NOT NULL,
  last_succeeded_at TIMESTAMPTZ,
  version           INT         NOT NULL DEFAULT 0
);

CREATE TABLE job_run (
  id           UUID PRIMARY KEY,
  job_name     TEXT        NOT NULL REFERENCES job_definition(name),
  status       TEXT        NOT NULL,
  attempt      INT         NOT NULL DEFAULT 1,
  trigger_type TEXT        NOT NULL,   -- SCHEDULED | MANUAL
  triggered_by TEXT,                   -- admin user id, when MANUAL
  queued_at    TIMESTAMPTZ NOT NULL,
  started_at   TIMESTAMPTZ,
  finished_at  TIMESTAMPTZ,
  heartbeat_at TIMESTAMPTZ,
  next_attempt_at TIMESTAMPTZ,
  reason       TEXT,
  message      TEXT,
  items_processed INT
);

CREATE UNIQUE INDEX job_run_one_active
  ON job_run (job_name)
  WHERE status IN ('PENDING', 'BLOCKED', 'RUNNING');

CREATE INDEX job_run_history ON job_run (job_name, queued_at DESC);
```

`job_definition.enabled` defaults false. A newly added job does not start
running the moment it is deployed.

---

## 9. Required tests

| Area | Case | Expected |
|---|---|---|
| Duplicate | Two triggers for one job, concurrently | One run, one `SKIPPED` with `ALREADY_ACTIVE` |
| Duplicate | Trigger while a run is `BLOCKED` | `SKIPPED`, not a second run |
| Duplicate | Trigger after the previous run reached a terminal state | New run created |
| Dependency | Dependency never succeeded | `BLOCKED` |
| Dependency | Dependency succeeded before this job's last success | `BLOCKED` |
| Dependency | Dependency succeeded after this job's last success | Runs |
| Dependency | This job never succeeded, dependency succeeded once | Runs |
| Dependency | Dependency currently `RUNNING` | `BLOCKED`, re-evaluated next tick |
| Dependency | Dependency reached `FAILED_TERMINAL` | Stays `BLOCKED`, warning raised |
| Dependency | Configuration introduces a cycle | Rejected on save |
| Dependency | Self-dependency | Rejected on save |
| Retry | First attempt fails, max 3 | `FAILED` then `PENDING`, attempt 2 |
| Retry | Third attempt fails, max 3 | `FAILED_TERMINAL` |
| Retry | Backoff timing across three attempts | 60 s, 120 s, 240 s |
| Retry | Job succeeds on attempt 2 | `SUCCEEDED`, attempt recorded as 2 |
| Timeout | Run exceeds `max_duration_ms` | `TIMED_OUT`, counts as a failed attempt |
| Crash | `RUNNING` row with heartbeat older than 60 s | `ORPHANED`, index released |
| Crash | `RUNNING` row with a live heartbeat | Untouched |
| Crash | Trigger after a run was orphaned | New run created |
| States | Transition attempted out of `SUCCEEDED` | Rejected |
| States | Transition attempted out of `FAILED_TERMINAL` | Rejected |
| States | Re-run of a failed job | New run row; the old row is unchanged |
| Trigger | Manual and scheduled paths | Identical state progression |
| Config | Job disabled mid-run | Current run completes; next trigger `SKIPPED` |
| Config | Cron expression changed | Re-registered without restart |

---

## 10. Open values

| Value | Needs |
|---|---|
| Heartbeat interval and stale threshold | 10 s / 60 s are starting values; the threshold must exceed the longest plausible GC pause |
| `max_duration_ms` per job | Measure each job once against the real dataset |
| Cron schedules | Decide alongside the import; `BPR_RETRAIN` is the expensive one |
| Blocked-too-long warning threshold | Depends on the slowest dependency's schedule |
