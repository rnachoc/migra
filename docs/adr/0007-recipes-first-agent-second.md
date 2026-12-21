# ADR 0007: Recipes first, agent second

- Status: accepted
- Date: 2026-12-21

## Context

Most of a Java migration is mechanical: package renames (`javax` to `jakarta`), dependency upgrades, API replacements, build plugin updates. Deterministic tools already do this well. A model doing the same work is slower, costs money, and is harder to verify.

## Decision

For each step of the migration plan:

1. Run the OpenRewrite recipes for that step first. The recipe list and the modules they come from are fixed in ADR 0001 and ADR 0006.
2. Build and test in the sandbox.
3. Only what is still broken goes to the agent: compilation errors, failing tests, and differences in recorded behavior.

The evidence report separates what recipes changed from what the agent changed.

## Consequences

- We can measure what the agent adds. Ablation A (recipes only) and ablation C (full Migra) run on the same set, as defined in `docs/EVALS.md`.
- Token cost is spent only on the hard part.
- If a recipe module cannot be used because of its licence (ADR 0006), the agent covers that step and the docs say so.

## Limitations

- Recipes can also change behavior silently (for example property renames that are ignored at runtime). The gate checks recipe output the same way it checks agent output.
- Recipe coverage for the newest Java and Spring versions may lag. ADR 0001 records what was verified and on which date.
