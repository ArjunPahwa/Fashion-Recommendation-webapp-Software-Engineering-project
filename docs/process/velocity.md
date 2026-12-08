# Velocity

Completed ideal days per increment. The first increment's commitment is a
guess; from the second the commitment is informed by the previous one — XP's
"yesterday's weather".

Estimates are never revised retrospectively to match the actual. The gap
between the two is the useful signal.

| Increment | Theme | Committed | Completed | Notes |
|---|---|---:|---:|---|
| 1 | Project setup and foundation | 1.5 | 0.75 | Schema, migrations, Docker, test harness, CI workflow. Specifications written before code are not counted as story points |
| 2 | Authentication and authorization | 2.0 | 1.25 | Register, login, RBAC, admin seeding. Four of five defects were in the test harness rather than the feature |
| 3 | Policy engine, persisted and administrable | 4.0 | 1.75 | Closed on what it delivered. Catalogue, orchestrator and recommendations moved out; see the drift log |
| 4 | Catalogue, orchestrator, recommendations, attribution | 2.5 | | The approved contribution. Must not be compressed |
| 5 | Scheduler core | 1.5 | | Restored on day 5: the proposal lists it as part of the main contribution |
| 6 | React frontend — three views with sign-in | 1.0 | | Demonstration requirement, confirmed on day 4 |
| 7 | Explanation validator and template fallback | 0.75 | | Restored once the deadline was relaxed |
| 8 | Latency measurement, README, retrospectives | 0.5 | | |

Completed to date: 3.75 ideal days.

## Observation after two increments

Both increments came in under estimate on the feature work and over on
infrastructure. Login took half its estimate because its specification was
written first; the test harness consumed four of the increment's five defects.

The estimates for increments 3 and 4 therefore carry a known bias: they assume
the harness now works, which is true, but they do not budget for the next
piece of unfamiliar Spring Boot 4 surface. The policy engine is plain Java with
no framework involvement, which is one reason it is expected to behave better
than the authentication layer did.

## Observation after three increments

The pattern from increments 1 and 2 reversed. Those came in **under** estimate
on feature work; increment 3 came in at 1.75 against a commitment of 4.0 — not
because the work was slower per story, but because the increment bundled three
themes and only one of them fitted the day. The estimate was wrong at the level
of scope, not of speed.

The prediction made after increment 2 was half right. The policy engine did
behave better than the authentication layer: being plain Java with no framework
involvement, it produced one defect against that layer's five, and that defect
came from diverging from a written specification rather than from Spring. What
the prediction missed was that removing the framework risk does not make a
three-theme increment fit a two-hour day.

Increment 4 is therefore committed at 2.5 for a single theme, which is the
first commitment on this project informed by a measured velocity rather than a
guess — 1.75 delivered in roughly one working day.

## Drift log

Stories dropped, split, deferred or re-prioritised, with the reason. A backlog
that never changes is evidence the process was not agile.

| Increment | Story | Change | Reason |
|---|---|---|---|
| 1 | Whole backlog | ~90% cut | The one-week code deadline was confirmed on day one. `docs/process/delivery-plan.md` records what is built, what is cut, and the drop order, decided in advance |
| 1 | S-05 catalogue | Deferred to increment 3 | It depends on the dataset import, which belongs with the catalogue work rather than with project setup |
| 2 | `/api/me`, `/api/admin/ping` | Added, unplanned | Role separation is untestable without one endpoint on each side of the boundary. `AdminPingController` is temporary |
| 2 | Admin seeding | Added, unplanned | Registration only creates `CUSTOMER`, so there was no route to an `ADMIN` account at all |
| 2 | Four registration tests | Deleted | Duplicated cases already covered more strongly elsewhere, which asserted database state as well as the response |
| 3 | Increment 3 | Split | Committed at 4.0 ideal days across three themes against a 2-to-3-hour day. Closed on the policy engine, its persistence and its administration API; catalogue, orchestrator and recommendations became increment 4 |
| 3 | S-26 attribution rows | Deferred to increment 4 | Structural, not scheduling: `policy_application.recommendation_id` references `recommendation (id)`, so attribution cannot be persisted before a recommendation exists. The engine already produces the attribution objects and tests assert them in memory |
| 3 | JSON Schema validation | Replaced | `policy-engine.md` specified a schema document. Roughly half the rules are cross-field — whether `GT` is legal depends on the type of the field named in the same condition — which JSON Schema cannot express, so a schema would have checked the easy half. Replaced by a Java validator plus a validating codec, and the specification was amended to match |
| 4 | Scheduler | Restored | The proposal's section 5.3 lists it as part of the main Category 3 contribution and section 10 puts it among the last things to drop. The delivery plan had dropped it first, inverting the author's own committed order. Found by re-reading the proposal against what had been built |
| 4 | FastAPI ML service | Dropped | The research pipeline had already written ranked candidate lists and embeddings to disk, so the service would have read files and forwarded them over HTTP. A process, a network hop and a failure mode for no decision and no inference |
| 4 | FAISS | Dropped, with a measurement | In the proposal's core scope. A brute-force scan of 4,982 products at 768 dimensions measures 2.29 ms at the median against a 500 ms p95 budget, so an index would optimise something that is not a cost |
| 4 | Incremental profile updates | Restored | Cut in increment 1. Reinstated at roughly 0.25 ideal days because it is what makes the demonstration interactive rather than static |
| 3 | Code deadline | Relaxed | Confirmed on day 4 as "the following week is fine". Capacity roughly doubles. Recorded in `delivery-plan.md` section 8 with what it does and does not change |
| 3 | Minimal UI | Promoted and enlarged | The plan ranked the UI first to shrink and allowed it to be server-rendered. It is a demonstration requirement: React, three views, real sign-in. The plan was wrong, not the requirement |
| 3 | Explanation validator | Restored | Would have been cut to protect the frontend under the seven-day constraint. Affordable once the deadline moved, and it is the project's strongest verification artifact |
| 3 | `POPULARITY` source | Redefined | The plan assumed purchase data in PostgreSQL. The application imports 2,000 customers, so counting its own `interaction` table would measure popularity among the sample rather than in the catalogue. Popularity became a precomputed aggregate over the full 12.7 million purchases, added in migration V2 |
