# ADR 0004: The sandbox has no network except the Maven proxy

- Status: accepted
- Date: 2026-12-21
- Built in phase 2 with three changes, recorded in ADR 0009: a gate in front of Reposilite, one network per run, and no host port.

## Context

The agent builds and tests untrusted legacy code and its own patches. Both can run arbitrary code during a Maven build (plugins, tests, annotation processors). If that code can reach the internet, the host filesystem or the hidden oracles, the results cannot be trusted and the host is at risk.

## Decision

Every build and test the agent triggers runs in a sandbox container with:

- An internal Docker network whose only reachable service is the Maven proxy (Reposilite). The proxy serves an allowlist of artifacts and logs every download. There is no route to the internet.
- A read-only root filesystem. Only the workspace and a temporary directory are writable.
- A non-root user.
- CPU, memory, process count and wall-clock limits.
- No Docker socket and no host paths mounted except the step workspace.
- The hidden oracle tests are never mounted (see principle 8 in `PLAN.md`).

Escape tests are part of the test suite. Each one tries to break a rule (reach an external host, read the oracle path, write outside the workspace, exceed a limit) and must fail.

## Consequences

- A build that needs a new artifact fails until a person adds it to the allowlist. That is intended: new dependencies are a reviewable event and show up as `OPEN_PR_FLAGGED`.
- The download log gives a complete list of what each step pulled in.

## Limitations

- Container isolation is not a virtual machine. A kernel or Docker escape is out of scope for this project.
- The allowlist must be curated. Phase 2 measures how much of that is manual.
