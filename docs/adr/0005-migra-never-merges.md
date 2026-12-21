# ADR 0005: Migra never merges

- Status: accepted
- Date: 2026-12-21

## Context

A migration changes production code. Even with a strong safety net, some behavior is not covered. The decision to accept a change belongs to a person who owns the code.

## Decision

- Migra opens pull requests. It never merges, approves, or pushes to a protected branch.
- The credentials Migra uses for the git host have no merge permission. In the demo, the Gitea account of Migra can open pull requests from a branch, and only a separate human account can merge.
- Each pull request carries an evidence report: recipes that ran, what the agent changed and why, tests and assertions before and after, replay result, mutation score, CVEs before and after, cost and tokens of the step, and a link to the trace.
- The demo uses a local Gitea, so it has no external side effects. GitHub mode is optional and documented separately.

## Consequences

- Throughput is limited by human review. That is why steps are small (principle 6 in `PLAN.md`).
- A test checks that the Migra account cannot merge.

## Limitations

- A person can still merge a bad pull request. Migra makes the evidence visible. It cannot make a reviewer read it.
