# Phase 9: Full gate and pull requests in Gitea with evidence

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md` and ADRs 0002 and 0005 first. Propose the session plan and wait for approval.

## Goal

- The gate uses every check: build, safety net, differential replay, mutation score, cheat patterns, CVEs, p95 latency budget.
- Pull requests in the local Gitea with the evidence report (ADR 0005). Migra's Gitea account cannot merge, and a test proves it.
- `make demo` runs a keyless end-to-end demo.

## Acceptance

- A run opens green pull requests and blocks the ones that touch the safety net.

This is the v0.5 cut (phases 0 to 9 plus a mini evaluation of ablations A and C).

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
