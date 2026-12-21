# Phase 12: Benchmark on the eval set and ablations A, B, C

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md` and `docs/EVALS.md` first. The definitions in `docs/EVALS.md` are fixed: do not change them in this phase. Propose the session plan and wait for approval.

## Goal

- `make eval` runs the full benchmark on the eval set (`SEED=1337`) and the open source targets.
- Every metric in `docs/EVALS.md` and ablations A (recipes only), B (agent alone) and C (full Migra).
- Reports committed under `evals/reports/` with commit, mode ("keyless baseline"), date and command. Counts next to percentages.

## Acceptance

- `make eval` reproduces the committed reports.

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
