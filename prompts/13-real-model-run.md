# Phase 13: Run with a real Claude model

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md`, `docs/EVALS.md` and ADR 0001 (section 3) first. Verify current model ids and prices on the web. Propose the session plan and wait for approval.

## Goal

- Run the benchmark with a real model. Either the author's subscription through `claude -p`, for personal use on the author's machine only, or an API key with a spend limit fixed in advance in the console.
- Publish numbers labelled "measured with <model> on <date>", next to the keyless baseline. Cost per KLOC.

## Acceptance

- Published numbers with model and date, reproducible with the documented command.

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
