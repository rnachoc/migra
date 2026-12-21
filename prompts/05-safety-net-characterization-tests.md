# Phase 5: Safety net II, characterization tests filtered by PIT

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md`, `docs/EVALS.md` and ADR 0001 (section 4, PIT versions) first. Propose the session plan and wait for approval.

## Goal

- The agent (fake model in this phase) proposes JUnit tests that pin the current behavior of the legacy app.
- Code keeps a test only if it compiles, passes 3 out of 3 times on the legacy app, and raises the PIT mutation score. PIT 1.17.4 on JDK 8 for both numbers.
- Accepted tests go into the protected safety net path.
- Publish the mutation score before and after in a committed report.

## Acceptance

- Only tests that pass 3/3 and raise the mutation score are kept.
- Before and after mutation scores are measured and committed, labelled "keyless baseline".

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
