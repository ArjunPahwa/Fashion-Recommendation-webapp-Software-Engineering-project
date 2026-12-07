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
| 3 | Catalogue, policy engine, recommendations | 4.0 | | The approved contribution. Must not be compressed |
| 4 | Explanations, minimal UI, measurement | 2.0 | | |

Completed to date: 2.0 ideal days.

## Observation after two increments

Both increments came in under estimate on the feature work and over on
infrastructure. Login took half its estimate because its specification was
written first; the test harness consumed four of the increment's five defects.

The estimates for increments 3 and 4 therefore carry a known bias: they assume
the harness now works, which is true, but they do not budget for the next
piece of unfamiliar Spring Boot 4 surface. The policy engine is plain Java with
no framework involvement, which is one reason it is expected to behave better
than the authentication layer did.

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
