# Increment 4 — catalogue, customers, retrieval

Theme: everything between a database with a policy engine in it and a system
that can actually recommend something.

Stories: S-05 catalogue import and browsing, S-06 catalogue endpoint, S-07
customer import, S-08 interactions, S-09 wishlist, S-18 rank fusion, S-21
policy persistence, S-27 profiles, S-28 onboarding, S-29 candidate sources.

---

## 1. What was delivered

| Piece | Notes |
|---|---|
| Fixture pipeline | `scripts/build_fixtures.py` streams 3.5 GB of transactions and writes four small artifacts. The raw dataset is never committed |
| Catalogue | 4,982 products with 768-dimensional embeddings held in memory; browse and detail endpoints; an administrator-triggered import |
| Customers | 2,000 imported with their purchase history, one demonstration account that can sign in, the rest with unusable password hashes |
| Profiles | Weighted, time-decayed mean of the embeddings a customer interacted with, recomputed on every interaction |
| Onboarding | Product picker across product groups, plus stated colour and product group preferences |
| Wishlist | Add, list and remove, built on the interaction log |
| Candidate sources | `POPULARITY`, `VISUAL`, `BPR`, behind one interface |
| Rank fusion | Weighted reciprocal rank fusion with rescaling to [0, 1] |
| Policy action model | Rebuilt as a sealed interface, which made three specified actions buildable |

---

## 2. Decisions

All of them are the author's and are recorded with their alternatives in
`docs/prompts.md`. The ones that changed the shape of the increment:

**The proposal was re-read against what had been built, and two commitments
had been missed.** Workflow scheduling is named in proposal section 5.3 as
part of the main Category 3 contribution, and section 10 puts it among the
last things to drop — the delivery plan had dropped it first. Wishlists are in
sections 3 and 11 and were absent. Both are now scheduled. This is the second
defect of the increment found by comparing an artifact against a written
specification rather than by a test failing, and the first where the
specification was the proposal itself.

**There is no FastAPI service.** The research pipeline had already written
ranked candidate lists and embeddings to disk, so retrieval is a lookup or an
in-memory scan rather than inference. The service would have read files and
forwarded them over HTTP.

**FAISS was dropped against a measurement rather than an opinion.** A
brute-force scan of 4,982 products at 768 dimensions measures 2.29 ms at the
median over 1,000 warmed runs, against the proposal's 500 ms p95 target.

**Imported interaction dates are rebased** so the dataset's last day becomes
the import day, with every gap preserved. Without it, decay is meaningless:
the data ends in September 2020, so at any sensible half-life every imported
purchase decays to nothing and all 2,000 profiles become noise. Declared as a
threat to validity, because relative recency survives and absolute recency
does not.

**Customers are selected from those that have BPR candidates**, so the
intersection cannot come out empty and every imported customer exercises all
three sources.

---

## 3. Verification

### What the tests are actually for

Four tests in this increment exist because of failure modes that produce
plausible-looking output rather than errors:

- **`leadingZerosSurvive`.** Article ids are zero-padded ten-character
  strings. Read as a number anywhere along the way, `0108775015` becomes
  `108775015` and no vector, popularity figure or recommendation matches it
  again. It surfaces as an empty result, never as an error.
- **`vectorRoundTripsThroughPostgres`.** The profile column is `REAL[]` with a
  `CHECK` on its length. A mapping that stored fewer elements would hand back
  a readable profile and completely wrong recommendations.
- **`fullyDecayedHistoryGivesNoProfile`** and **`cancellingVectorsGiveNoProfile`.**
  Both produce a zero vector, and normalising one divides by something
  indistinguishable from zero. The resulting `NaN` would travel into every
  similarity score it touched and be very hard to trace back.
- **`popularityDoesNotFilterUnavailable`.** Asserts the source *does* propose
  an unavailable product. It reads like a bug until you reach proposal section
  5.1, which makes excluding them a hard constraint — a policy. The test stops
  a future `WHERE available` creeping in and quietly moving a recommendation
  decision out of the engine.

### Determinism, in four places

Floating-point addition is not associative, and anywhere the system sums or
orders without saying how, the answer can change for no reason. This
increment added three more guards to the one the policy engine already had:
the profile calculation sorts before summing; the visual source breaks ties by
product id rather than by position in the vector file; and fusion walks
sources in enum order so a map's iteration order cannot change a score. Each
has a test comparing raw bits rather than values.

### Measurement

The brute-force scan was measured properly rather than asserted: 1,000 warmed
runs, p50 2.29 ms, p95 2.56 ms, p99 3.44 ms, for 3,826,176 multiply-adds. An
earlier claim of "sub-millisecond" in conversation was wrong and is corrected
here.

---

## 4. Defects

One defect and two observations; the full entries are in
`docs/defect-log.md`.

**Defect 10 — a foreign key violation against rows created three lines
earlier.** `CustomerRepository.save` queues an insert in Hibernate's
persistence context, which flushes at commit, while the interaction rows are
written with `JdbcTemplate`, which reaches the connection immediately. Seven
tests failed. It is a fifth root cause and the first that is purely about
*timing*: every earlier defect was a wrong fact, this was a correct fact with
a wrong model of when it takes effect. The mixing is kept deliberately — the
real import writes 53,509 interaction rows, which belongs in a JDBC batch —
so the cost is one flush that has to be explicit and commented.

**An observation that is not a defect.** Two compilation errors reached the
author this increment: a missing `throws Exception` and a missing import. Both
are the same gap — the assistant can compile plain Java locally but nothing
that depends on Spring or JPA, so for those files the first compiler is the
author's. The mitigation adopted is a bare-name-against-imports scan before
handing over, which would have caught the second.

**A second observation.** A stale copy of a file was read twice during the
increment and nearly acted on once. Re-reading before editing is now the rule,
after a near-miss on `application.properties` and a real one on
`policy-engine.md`.

---

## 5. The action model, and what a refactor deleted

`PolicyAction` was a record carrying a kind and a nullable number.
`policy-engine.md` section 3.4 specifies `ENABLE_SOURCE` and `DISABLE_SOURCE`
as taking an array of source names and `CAP_PER_CATEGORY` an integer, none of
which a number can hold, so all three were specified and unimplemented — the
validator said so in a comment, honestly, for three increments.

Rebuilt as a sealed interface with one variant per action. The interesting
result is what disappeared rather than what was added:

- **"EXCLUDE must not carry a value" stopped being a rule.** `Exclude` has no
  field to hold one, so the validator cannot be asked to enforce it and its
  test was deleted. The check survives only in the codec, where JSON can
  still offer a value.
- **`then.unsupported` is gone.** It existed solely because the old shape
  could not express three actions.

And two things the specification had claimed since increment 1 became
testable: a `PRE_RETRIEVAL` policy disabling `VISUAL` and `BPR` — the
cold-start mechanism, with no branch in the orchestrator — and the rejection
of a source action naming no sources, which would otherwise be an action that
silently changes nothing.

`CAP_PER_CATEGORY` becoming buildable also unblocks diversity re-ranking,
which is in proposal section 10's core scope and had been missed from the
plan.

---

## 6. AI tooling

The standing-constraints approach held: `CLAUDE.md` is read before each task
and gained three sections this increment, each prompted by something going
wrong rather than by planning. Section 9 now states that the design decisions
belong to the author, after the author observed that the assistant was
deciding and documenting afterwards. Section 2b states four rules for request
and response types, after both importers' internal summary records were found
being serialised straight to HTTP. Section 1 was rewritten when the FastAPI
service was dropped.

Pure logic was verified by the assistant before reaching the repository, by
compiling it against standalone harnesses: 46 assertions for the policy codec,
later 57; 15 for the profile calculation; 14 for the visual source; 20 for
rank fusion; 18 for the vector store. Everything needing Spring or a database
was verified only by the author running the suite, which is where both
compilation errors surfaced.

---

## 7. Retrospective

The increment delivered more than it committed, which is the first time that
has happened, and the reason is not speed. Three pieces — onboarding,
preferences and the wishlist — came from the author questioning an assumption
rather than from the plan: *"aren't we only going to use the customers from
the csv as data to test against"* exposed that the cold-start path had no
profile at all, and the answer turned into a feature the proposal already
required.

The weakness is unchanged from increment 3 and is now four increments old:
**neither review agent has been run.** The review is this project's documented
substitute for pair programming, which the professor explicitly ruled out as
an AI role, so leaving it unused undermines a process claim rather than
skipping a nicety.

---

## 7a. A process deviation: one branch, two increments

`CLAUDE.md` section 9a requires one branch per increment, merged by pull
request. Increments 3 and 4 are both on `increment/03-policy-engine`, sixteen
commits, never merged. Increment 3 was closed in its documentation and the
next increment simply continued on the same branch; nobody noticed because
the rule has no enforcement and the work never stopped.

Recorded rather than tidied away. Splitting sixteen commits after the fact
would produce a history that never happened, which is worth less than an
accurate record of a rule that did not survive contact with the work. The
branch is merged as one pull request covering both increments, and increment
5 starts on a branch of its own.

What the deviation actually cost: the review that section 9a attaches to a
pull request did not happen at the end of increment 3, so two increments of
work are reaching review together. That is the real damage, not the branch
name.

---

## 8. Exit criteria

| Criterion | Status |
|---|---|
| Catalogue imported with ids, attributes and vectors intact | Met |
| Customers, history and profiles imported, reproducibly | Met |
| A signed-in customer can browse, interact, wishlist and state preferences | Met |
| A new account builds a profile from onboarding alone | Met |
| Three candidate sources, each empty-safe | Met |
| Incomparable scores fused by rank and rescaled before policy | Met |
| Every specified policy action is buildable | Met |
| Orchestrator selects sources from `PRE_RETRIEVAL` policies | Moved to increment 5 |
| A recommendation request returns products | Moved to increment 5 |
| Attribution rows written | Moved to increment 5 — still blocked on a recommendation existing |
| `reviewer` agent run on the branch diff | Not done |
| Pull request opened | Covering increments 3 and 4 together; see section 7a |
