# Explanation Generation and Validation — Design Specification

Status: design, pre-implementation. Authored before any code.

Package: `com.example.softwareproject.explanation`

---

## 1. The problem this solves

The research pipeline already asks a local LLM for recommendation
explanations, and its prompt carries a long list of constraints: never say
"preference", never invent counts, treat supplied counts as exact, acknowledge
absent evidence. Those constraints are **instructions only**. Nothing checks
the output. A model that ignores them produces a confident, fluent,
unverifiable claim about a customer's purchase history, and the system has no
way to know.

This subsystem makes those constraints enforceable.

---

## 2. Core design decision: make the output checkable by construction

Validating free prose is unreliable — it needs the system to understand what a
sentence claims. So the LLM is not asked for prose alone. It is asked for
**structured output in which every factual claim is declared separately and
cites the evidence it rests on**.

```json
{
  "explanations": [
    {
      "productId": "0123456789",
      "rank": 1,
      "text": "A black jersey top. The customer previously purchased items in Black 53 times, and items in the Jersey Basic group 12 times.",
      "claims": [
        { "attribute": "colour_group",  "value": "Black",        "count": 53 },
        { "attribute": "product_group", "value": "Jersey Basic", "count": 12 }
      ]
    }
  ]
}
```

Validation is then a comparison of structured values against structured
evidence, not an attempt to parse meaning. This is what turns an unverifiable
step into a verifiable one, and it is the central engineering claim of this
subsystem.

---

## 3. Evidence construction

Built in Spring Boot from Postgres, before any prompt exists. This is a port of
`build_product_evidence` from the research pipeline, moved from pandas to SQL.

For each recommended product, for each of its attributes
(`product_type`, `colour_group`, `product_group`, `department`), count the
customer's prior purchases carrying that attribute value.

```
Evidence {
  productId
  attributes: Map<attribute, value>
  counts:     Map<attribute, int>     // 0 is a legitimate value and must be present
}
```

A count of zero is recorded explicitly, never omitted. An absent key and a zero
count are different facts, and the validator must be able to tell "no purchases
of this colour" from "this attribute was not supplied."

The evidence set is the **sole** source of truth for validation. Nothing the
model returns is accepted because it looks plausible.

---

## 4. Validation rules

Applied per explanation. An explanation fails if any rule fails.

| # | Rule | Rationale |
|---|---|---|
| 1 | `productId` is in the recommendation set | Catches explanations of products that were never recommended |
| 2 | Every claim's `(attribute, value, count)` matches an evidence row exactly | The core check |
| 3 | Every integer appearing in `text` also appears as a `count` in `claims` | Catches a fabricated number embedded in prose while `claims` stays honest |
| 4 | `text` contains no forbidden vocabulary | `preference`, `preferred`, `prefers`, `favourite`, `favorite`, `loves`, `likes`, `enjoys` — frequency is behaviour, not preference |
| 5 | A claim with `count = 0` is not phrased as supporting evidence | Zero evidence must be acknowledged, not asserted |
| 6 | `text` is between 1 and 2 sentences | The prompt's stated length limit, enforced |
| 7 | No claim references an attribute outside the evidence attribute set | Catches invented attributes |

Rule 3 is the load-bearing one. A model can emit correct `claims` and still
write "purchased black items 73 times" in the prose. Scanning the text for
integers and requiring each to appear in `claims` catches that, and integer
extraction is reliable precisely because it does not involve understanding
meaning.

Rules 2 and 3 together mean a number can only reach the user if it came from
the database.

---

## 5. Retry and fallback

Validation is **per explanation**, and retry is per explanation. If nine of ten
validate, only the tenth is regenerated. Regenerating all ten wastes the nine
that were correct and risks breaking them.

```
attempt 1:  standard prompt
            → validate each explanation
            → keep those that pass

attempt 2:  for the failures only, prompt again with the specific violations
            named: "you claimed colour_group Black count 73; the evidence says
            53", plus the evidence re-stated
            → validate

attempt 3:  as attempt 2, with the failing products reduced to one per request
            → validate

after 3:    deterministic template for anything still failing
```

### 5.1 Template fallback

Generated from the evidence by string construction, so it is valid by
definition:

```
"{product_type} in {colour}. The customer previously purchased
 {colour_count} items in this colour and {group_count} items in this
 product group."
```

Where a count is zero the clause is replaced with an explicit acknowledgement
rather than omitted: "no previous purchases recorded in this colour."

The template is not a failure mode to hide. The response marks the explanation
`source = TEMPLATE`, and that is surfaced in the admin interface.

---

## 6. Asynchronous generation

Explanations never block a recommendation response. The 500 ms p95 budget has
no room for local LLM inference, which takes seconds.

```
GET /recommendations           → returns immediately, each item carries
                                 explanationStatus: READY | PENDING
                                 and explanation when READY

Explanation job                → generates, validates, retries, caches

GET /recommendations/{id}/explanations
                               → returns whatever is READY now
```

### 6.1 Cache key

```
hash(customerId, orderedProductIds, evidenceVersion, promptVersion, modelName)
```

All five components matter. Omitting `promptVersion` serves explanations
generated under an older set of constraints. Omitting `evidenceVersion` serves
an explanation whose counts were true last week — which is precisely the
failure this subsystem exists to prevent.

---

## 7. Metrics (and why they are a deliverable)

Recorded per attempt, per explanation:

```sql
CREATE TABLE explanation_attempt (
  id             UUID PRIMARY KEY,
  customer_id    TEXT        NOT NULL,
  product_id     TEXT        NOT NULL,
  attempt        INT         NOT NULL,
  outcome        TEXT        NOT NULL,  -- VALID | INVALID | MALFORMED | TIMEOUT
  violations     TEXT[],                -- rule numbers that failed
  latency_ms     INT,
  model_name     TEXT        NOT NULL,
  prompt_version TEXT        NOT NULL,
  created_at     TIMESTAMPTZ NOT NULL
);
```

This table answers a question the project brief asks directly: how was the AI's
output verified, and what did verification catch? The first-attempt validation
rate and the distribution of violated rules are a measured result about a local
8B model's constraint adherence — not a claim that the constraints were
followed.

Report these honestly, including a high failure rate if that is what occurs. A
validator that never fires has not been shown to work.

---

## 8. States

Per explanation:

```
PENDING ──> GENERATING ──> VALID
                  │
                  ├──> INVALID ──> GENERATING    (attempt < 3)
                  │          └──> TEMPLATE       (attempts spent)
                  │
                  ├──> MALFORMED ──> GENERATING  (JSON unparseable)
                  │            └──> TEMPLATE
                  │
                  └──> TIMEOUT ──> TEMPLATE      (LLM unreachable)
```

`VALID` and `TEMPLATE` are terminal. There is no state in which an unvalidated
explanation reaches a customer.

---

## 9. Required tests

| Area | Case | Expected |
|---|---|---|
| Rule 1 | Explanation for a product not in the set | Invalid, rule 1 |
| Rule 2 | Claim count 73 where evidence says 53 | Invalid, rule 2 |
| Rule 2 | Claim value "Dark Blue" where evidence says "Blue" | Invalid, rule 2 |
| Rule 2 | Claim exactly matching evidence | Valid |
| Rule 3 | Correct `claims`, fabricated number in `text` | Invalid, rule 3 |
| Rule 3 | A number in `text` that is a product size, not a count | Invalid — documented limitation; the prompt forbids other numerals |
| Rule 4 | Text containing "preference" | Invalid, rule 4 |
| Rule 4 | Text containing "Preferred" (capitalised) | Invalid — matching is case-insensitive |
| Rule 5 | Claim with count 0 asserted as evidence | Invalid, rule 5 |
| Rule 5 | Count 0 explicitly acknowledged as absent | Valid |
| Rule 6 | Three-sentence text | Invalid, rule 6 |
| Rule 7 | Claim on an attribute not in the evidence set | Invalid, rule 7 |
| Retry | 9 of 10 valid | Only the 1 failure regenerated |
| Retry | Failure on attempt 1, pass on attempt 2 | Valid, attempt recorded as 2 |
| Retry | Failure on all 3 attempts | Template, `source = TEMPLATE` |
| Retry | Violations are named in the attempt-2 prompt | Prompt contains the expected and actual values |
| Malformed | LLM returns prose instead of JSON | `MALFORMED`, retried |
| Malformed | LLM returns JSON missing `claims` | `MALFORMED`, retried |
| Malformed | LLM returns valid JSON with an empty explanations array | `MALFORMED`, retried |
| Timeout | Ollama unreachable | Template immediately, no retry loop |
| Template | Evidence with all counts zero | Template acknowledges absence, passes all rules |
| Template | Template output run through the validator | Valid by construction |
| Async | Recommendation request while explanations pending | Returns with `explanationStatus: PENDING`, under latency budget |
| Cache | Same inputs twice | Second call served from cache, no LLM invocation |
| Cache | `promptVersion` changed | Cache miss, regenerated |
| Cache | Evidence changed after a new purchase | Cache miss, regenerated |

---

## 10. Known limitation to state in the report

Rule 3 scans for integers. A legitimate numeral in the product name — a size,
a product code — would be flagged as an unsupported count. This is mitigated by
the prompt forbidding numerals other than evidence counts, and by the template
fallback, but it is a false-positive source and should be reported as one
rather than discovered by an examiner.

The honest framing: the validator is tuned to prefer false positives over false
negatives. A spurious template is a minor cost; a fabricated purchase count
shown to a customer is the failure this subsystem exists to prevent.

---

## 11. Amendment — 2026-12-10, against the system as built

Appended rather than edited above. Every decision below is the author's.

### 11.1 Scope: no recommendation persistence

Nothing persists `recommendation` or `recommendation_item` rows, and section 6
assumed a stored recommendation id. Persisting every request would put a
database write on the 500 ms path for the sake of a key. Instead:

- `GET /api/recommendations` starts generation for the products it returns and
  reports `explanationStatus` (`READY` or `PENDING`) without waiting.
- `GET /api/recommendations/explanations?products=…` returns whatever is ready
  for that customer and that ordered list. The customer comes from the token,
  never the request.
- Results are held in an in-process Caffeine cache under the section 6.1 key.
  The `explanation` table is not written. `explanation_attempt` is, because
  the metrics in section 7 are a deliverable.

`evidenceVersion` in the key is a hash of the evidence itself. A new purchase
changes a count, which changes the hash, which is the cache miss section 9
requires, with no version counter to keep in step.

### 11.2 Rule 5, mechanically

For a claim with count 0, any sentence that names the claim's value must also
contain an acknowledgement phrase from a fixed list ("no previous purchases",
"not purchased", "never purchased", …), matched case-insensitively. The
numeral `0` may not appear in the text at all. This keeps section 2's
principle: the validator compares strings and never interprets meaning. Unusual
but honest phrasing is a false positive and falls back to the template, which
section 10 already accepts.

The template therefore states absence in words and carries no claim for a zero
count, so it passes rule 5 by construction.

### 11.3 Ollama

Runs on the host as installed, not in Compose. The application reads
`OLLAMA_URL` (default `http://localhost:11434`) and `OLLAMA_MODEL` (default
`qwen2.5:3b`), with temperature 0 and a fixed seed (`OLLAMA_SEED`, default 42).

The default was first set to `qwen2.5:7b`. The author changed it to
`qwen2.5:3b` on 2026-12-10, so that this document and the planned measurement
describe the same model: the 3b was already installed, and the 7b download
was judged not worth the time. No larger model will be compared;
`docs/measurements.md` section 5 records that as a limitation. If the model
is unreachable, the attempt is recorded as `TIMEOUT` and a template is served
at once, per section 8. Model weights are never in the repository.

**Provisional, not measured.** Two values in this design have not been
measured, and nothing here should be read as a finding about them. See
`docs/measurements.md` section 4.

- The read timeout of 120 s (`OLLAMA_READ_TIMEOUT_MS`) is a starting value.
  It is settled by the generation-time distribution of the real prompts on
  the machine that serves them, set near its tail.
- The first-attempt validation rate, the retry rate and the template fallback
  rate are unknown. They are settled by the measurement in
  `docs/measurements.md` section 4: a fixed sample, with temperature 0 and
  seed 42, the three rates reported together.

The measurement was deferred on 2026-12-10, because no GPU was available.

### 11.4 Evidence counts

A count is the number of the customer's `PURCHASE` interactions whose product
carries the value: transactions, not distinct products, as in section 2's
example ("purchased items in Black 53 times"). Likes, wishlist entries and
views are not purchases and do not count, so a new account sees zeros, and
the zeros are stated.

An attribute the product does not have is absent from the evidence, so rule 7
rejects any claim about it.

### 11.5 Results made while the model was unreachable

Cached for one minute rather than 24 hours, by the author's decision. A
template produced because Ollama could not be reached says nothing about what
the model would have written. Kept for a day, it would outlive the outage: in
a demonstration where Ollama starts late, the first customers would see
templates until the next day. One minute rather than zero, so that an outage
does not make every request wait again for a connection that will be refused.
Templates produced after the model answered and failed validation keep the
full 24 hours: those are the model's real result.

## 12. Amendment — 2026-12-10, the server writes every number (defect 21)

Section 4 promised that "a number can only reach the user if it came from
the database". The rules did not keep it. Rule 3 saw digits only, so "three
pairs of trousers" passed with no claim at all. And nothing tied a number in
the text to the claim it belonged to, so a true count stated against the
wrong attribute passed rules 2 and 3. The reviewer found both
(`docs/defect-log.md`, defect 21).

By the author's decisions on 2026-12-10, the promise is now kept by
construction: **the model never writes a number, and never writes an
evidence value in a statement about purchases. It writes placeholders, and
Spring Boot fills them in from the evidence.** This supersedes the output
contract of section 2, rules 2, 3, 5 and 7 of section 4, and the claim
messages of section 5.

### 12.1 The contract

```json
{"explanations":[{"productId":"0123456789","rank":1,
  "text":"A vest top in {colour_group}. The customer previously purchased items in {colour_group} {colour_group.count} times."}]}
```

- **Placeholders.** `{attribute}` is replaced by the attribute's value, and `{attribute.count}` by the customer's purchase count for that value. The attribute is one of `product_type`, `colour_group`, `product_group` and `department`.
- **No `claims` array.** The placeholders are the claims: each names an evidence attribute, and the server, not the model, supplies the fact. A `claims` field, if one is sent, is ignored. Two declarations of the same fact could disagree, so there is one.
- **Order of work.** The validator checks the text as the model wrote it, with the placeholders still in. Only text that passes is rendered.
- **The prompt no longer shows counts.** For each attribute it gives the value and either "no purchases" or an instruction to use `{attribute.count}`. The model needs to know which counts are zero, for rule 5, but it never needs the number itself, so it is never given one to copy or misstate.

### 12.2 The rules

| # | Rule | Replaces |
|---|---|---|
| 1 | `productId` is in the recommendation set | Unchanged |
| 2 | Every `{...}` in the text is one of the eight placeholder forms | Old rule 2 (claim matches evidence), which needs no check when the server writes the value |
| 3 | The text contains no digit, and no quantity word: cardinal numbers zero to twenty, the tens, hundred, thousand, once, twice, thrice, dozen, several, few, many, multiple, numerous | Old rule 3, which saw digits only |
| 4 | No forbidden vocabulary | Unchanged |
| 5 | No `{a.count}` placeholder for an attribute whose count is zero, and every sentence containing `{a}` for such an attribute contains an acknowledgement phrase (section 11.2) | Old rule 5, restated over placeholders |
| 6 | One or two sentences | Unchanged |
| 7 | Every placeholder names an attribute present in this product's evidence | Old rule 7, restated over placeholders |
| 8 | Every `{a.count}` appears in a sentence that also contains `{a}` | New: binds each count to its own value |

Rule 3 includes vague amounts, by the author's decision: "many black items"
is a quantity claim the database did not make. The cost is that some honest
prose is rejected ("a black one"). The retry or the template covers it.

### 12.3 The template

The template (section 5.1) is written in placeholder form, and goes through
the same validator and the same renderer as model output. "Valid by
construction" is then a claim the test suite checks, rather than one taken
on trust, and there is one rendering path rather than two.

### 12.4 What this still does not catch

- **Free description of the product.** "A red top", when the evidence says Black, is not a statement about the customer's purchases, and rule 8 binds only placeholders. The author accepted this when choosing placeholders.
- **Claims about purchase history that carry no number.** "You have bought trousers before" names nothing the validator can compare, and no rule detects it. The prompt forbids it; nothing checks it.
- **Sentence-level binding.** Rule 8 checks that a count and its value share a sentence, not that the grammar connects them. "{colour_group.count} {product_type} items, all in {colour_group}" passes.

### 12.5 Versioning

`PROMPT_VERSION` becomes `v2`. It is part of the cache key, so no output
written under the old contract is served after the change.

## 13. Amendment — 2026-12-10, failures outside the model (defects 27 to 30)

Each fix was the author's decision. Every case of the CLAUDE.md section 7
rule now ends in templates or a recommendation without explanations, and none
ends in an error or in a PENDING that never resolves.

| Case | Before | Now | `reason` |
|---|---|---|---|
| Starting generation fails inside the recommendation request (defect 27) | The request returned a 500, although its recommendations were already computed | The recommendations are returned without `explanationStatus`, and a warning is logged. Polling the explanations endpoint starts generation again | none |
| The worker's queue is full (defect 28) | The queue had no limit, so the backlog and the wait grew without bound | The queue holds `app.explanations.queue-capacity` tasks, 100 by default. When it is full, the request is answered at once with templates, cached for one minute as in section 11.5. **The 100 is PROVISIONAL:** it is a guess, not derived from a measurement | `EXPLANATIONS_BUSY` |
| Generation throws an error of the application's own (defect 30) | Nothing was cached, so every poll retried, failed the same way and stayed PENDING | Templates, cached for one minute, and the error logged at ERROR | `GENERATION_FAILED` |
| A result arrives between a cache miss and the claim (defect 29) | The same generation ran twice | The cache is checked again after claiming | not applicable |

An unreachable model keeps the reason `LLM_UNAVAILABLE` (section 11.5).
`ExplanationResult` carries a `Fallback` value in place of the
`modelUnavailable` flag, and every fallback has the one-minute lifetime.
