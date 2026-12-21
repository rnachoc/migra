# ADR 0002: The model proposes, the tests decide

- Status: accepted
- Date: 2026-12-21

## Context

Code agents say "done" when the build compiles and the tests pass. That signal is weak. An agent can reach it by deleting a test, weakening an assertion, swallowing an exception, or changing behavior that no test covers. Reviewers know this, so they do not trust agent pull requests.

## Decision

The agent only proposes patches. It never decides whether a step is finished.

A deterministic gate written in Java decides the outcome of every step. The gate is a set of declarative rules with their own unit tests. It reads facts produced by deterministic tools (build result, safety net result, differential replay, mutation score, cheat checks, CVE scan, latency budget) and returns exactly one of:

| Outcome | Meaning |
|---|---|
| `OPEN_PR` | Every rule passes. Migra opens a pull request with the evidence. |
| `OPEN_PR_FLAGGED` | Every blocking rule passes, but a warning needs a named reviewer (for example a new dependency, or p95 latency 10 to 20 percent higher). |
| `RETRY` | A rule failed and the step still has budget. The agent gets the failure summary and tries again. |
| `ESCALATE` | The budget is spent or the failure is outside what the agent may fix. A person gets a diagnosis. |
| `ABORT_STEP` | A hard rule failed (for example a cheat attempt or a sandbox violation). The step stops. |

The model never sees the gate rules as something it can negotiate. It only sees the reason a patch was rejected and an actionable hint.

## Consequences

- The quality of a run does not depend on how confident the model sounds.
- Every gate decision is reproducible from the recorded facts. Gate decisions go to the audit log.
- The gate is ordinary Java code with tests, so a reviewer can read exactly what "green" means.
- Measured results compare an agent alone with the agent behind the gate (ablations B and C in `docs/EVALS.md`).

## Limitations

- The gate is only as strong as the safety net. Behavior that no characterization test, recorded request or oracle covers can still change. Hidden oracles exist to measure how often that happens, not to prevent it.
- Thresholds (latency budget, flagged ranges) are judgment calls. They are written in code and documented, but they are not proven right.
