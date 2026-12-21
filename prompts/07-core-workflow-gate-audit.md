# Phase 7: Core, Temporal workflow, gate, audit log, outbox

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md`, `docs/ARCHITECTURE.md` and ADRs 0002 and 0005 first. Propose the session plan and wait for approval.

## Goal

In `core/` (Java 25, Spring Boot 4.2, layers controller, service, repository):

- Temporal workflow for a run and its steps.
- Declarative gate: rules with their own unit tests, returning `OPEN_PR`, `OPEN_PR_FLAGGED`, `RETRY`, `ESCALATE` or `ABORT_STEP`.
- Append-only, hash-chained audit log in PostgreSQL, and an independent verifier (separate entry point) that detects tampering.
- Kafka events through a transactional outbox.
- Roles by API key.

## Acceptance

- A gate test for every possible outcome.
- The audit verifier detects a modified, deleted and reordered entry.

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
