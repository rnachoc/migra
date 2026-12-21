# Phase 2: Sandbox, Maven proxy allowlist and tool server

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md`, `PLAN.md` (principles 3, 4, 5) and ADRs 0001 and 0004 first. Propose the session plan and wait for approval.

## Goal

- Configure Reposilite as a proxy of Maven Central with an allowlist of artifacts. Every download is logged with step id, coordinates and time.
- Sandbox runs join only the internal `sandbox` network, with read-only root, non-root user, CPU, memory, pids and wall-clock limits, and no host paths except the step workspace.
- The sandbox tool server, with input validated in code:
  - `list_files`, `read_file`, `search_code`: read-only, inside the workspace.
  - `apply_patch(unified_diff)`: rejects protected paths, oversized patches and every cheat pattern of principle 4, with the reason and an actionable hint.
  - `run_build`, `run_tests(filter)`: time-limited, return a compact failure summary parsed from surefire reports, never the full log.
  - `lookup_migration_note(key)`: curated notes with a link to the official source.
- Every rejected cheat writes `CHEAT_ATTEMPT_BLOCKED` (the audit log itself lands in phase 7; until then a local append-only event file).

## Acceptance

- Escape tests fail as they should: external host, oracle path, writing outside the workspace, each limit.
- Each cheat pattern has a test that blocks it.

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
