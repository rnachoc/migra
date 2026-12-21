# Phase 11: Shadow traffic

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md` and `docs/TRAPS.md` first. Propose the session plan and wait for approval.

## Goal

`shadow/` in Java: a proxy that mirrors traffic to the old and the migrated version running side by side, compares responses after normalization, and publishes divergences to Kafka. Promotion is decided by thresholds in code.

## Acceptance

- A demo with a trap that only appears under realistic traffic, and is detected.

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
