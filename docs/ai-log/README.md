# AI Development Log

One file per increment: `increment-01.md`, `increment-02.md`, and so on.

The project brief requires documentation of AI tooling architecture, prompt
engineering and agent configuration, verification and validation, and
architectural ownership. This folder plus `../defect-log.md` plus the git
history of `../../CLAUDE.md` cover all four.

Write each file while the increment is fresh. Reconstructing it afterwards
produces a summary rather than a record, and it reads like one.

## Template

```markdown
# Increment N — <name>

**Dates:** YYYY-MM-DD to YYYY-MM-DD

## Stories in this increment

| ID | Story | Estimate | Actual | Status |
|---|---|---|---|---|

Dropped or re-prioritized, and why:

## Design decided before implementation

What I designed myself, and the artifacts produced (diagrams, schema, algorithm).
This is the architectural-ownership record — it must predate the code.

## AI tooling used

| Tool | Used for |
|---|---|

## Constraints given

Changes made to CLAUDE.md during this increment, and why. Reference the commits.

## Prompts and refinement

The instructions that mattered, and how they were refined. Include what was
rejected and the reason — a prompt that had to be corrected is better evidence
than one that worked first time.

## Verification

- Tests written before implementation:
- reviewer agent findings:
- adversarial-tester findings:
- Defects logged (reference defect-log.md rows):

## What I would do differently

The retrospective. One honest paragraph.
```

## Note on honesty

Record what actually happened, including the times the AI produced something
wrong, something insecure, or something that had to be thrown away. A log
showing only successes invites the question of what was left out. The failures
are the part that demonstrates verification was real.
