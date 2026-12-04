# Defect Log

Every defect found in AI-generated code, recorded when it is found.

This is the primary Verification & Validation artifact for the project report.
The brief asks how AI output was verified; this table is the evidence. It cannot
be reconstructed later from memory — add a row at the time, even a rough one.

Record the defect whatever found it: a failing test you wrote first, the
`reviewer` agent, the `adversarial-tester` agent, your own reading, or a bug
that surfaced at runtime.

| # | Date | Increment | Component | How found | Defect | Severity | Fix | Root cause |
|---|---|---|---|---|---|---|---|---|
| | | | | | | | | |

## Column notes

- **How found** — test-first, reviewer agent, adversarial-tester agent, manual
  review, runtime. Keep the vocabulary fixed so the column can be counted.
- **Severity** — `critical` (security, data loss, wrong recommendations),
  `major` (feature broken), `minor` (cosmetic, logging, naming).
- **Root cause** — why the AI produced it: ambiguous instruction, missing
  constraint in `CLAUDE.md`, hallucinated API, outdated library knowledge,
  misread specification, my own specification error. This column is what makes
  the report interesting rather than a list of bugs.

## What to do with it at the end

Count by **how found** and by **root cause**. Those two counts answer the
brief's question directly: which verification methods actually caught things,
and which failures were the AI's versus failures of the instructions given to
it. If a root cause recurs, the fix belongs in `CLAUDE.md` — and that edit
shows up in its git history, which is the prompt-refinement record.
