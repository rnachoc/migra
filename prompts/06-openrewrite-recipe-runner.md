# Phase 6: OpenRewrite recipe runner per DAG step

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md` and ADRs 0001, 0006 and 0007 first. Propose the session plan and wait for approval.

## Goal

- First, run `rewrite:discover` against the pinned BOM and plugin (ADR 0001) and confirm every recipe name. Update ADR 0001 with what was found.
- For each DAG step, the runner applies the recipes for that step in the sandbox and records which recipes ran and what they changed.
- Recipe modules stay external dependencies (ADR 0006): never vendored.

## Acceptance

- Ablation A (recipes only) measured on the dev set, with the definitions in `docs/EVALS.md`. Dev numbers stay internal; they are not published.

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
