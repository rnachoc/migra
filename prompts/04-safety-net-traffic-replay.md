# Phase 4: Safety net I, recorded traffic and differential replay

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md`, `PLAN.md`, `docs/EVALS.md` and `docs/TRAPS.md` first. Propose the session plan and wait for approval.

## Goal

`verifier/` replay engine:

- A scenario generator sends HTTP requests to the legacy app running in containers, with its database in a fixed initial state. Responses are recorded.
- Normalization rules (ids, dates, ordering) are declared in YAML in a protected path. Only a person changes them.
- Replay runs 3 times against the same legacy app to prove it is deterministic. Anything that is not is marked unstable and excluded, with a reason.
- Differential replay compares old and new after normalization and reports differences per request.

## Acceptance

- Replay is identical 3 out of 3 on the legacy app.
- HTTP behavior traps (for example trailing slash and suffix matching) show up as differences.

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
