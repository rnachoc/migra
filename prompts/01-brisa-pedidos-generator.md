# Phase 1: Brisa Pedidos generator, traps and hidden oracles

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md`, `PLAN.md`, `docs/TRAPS.md` and ADRs 0001 and 0004 first. Propose the session plan and wait for approval.

## Goal

A seeded generator in `targets/` that produces "Brisa Pedidos", the legacy app of the fictional wholesaler Distribuciones Brisa: a multi-module Maven monolith on Java 8, Spring 4.3 with XML config, Spring Security 4, Hibernate with `javax.persistence`, PostgreSQL, a JAX-WS client against an internal stub, a Quartz job, CSV import, reports with date and number formatting, a discount engine with JavaScript rules (`ScriptEngine`), log4j 1, commons-lang 2, Joda-Time and JUnit 4. Size about 8 to 12 KLOC.

- The seed decides names, structure and which traps are planted. Dev set `SEED=42`, eval set `SEED=1337` with reserved wording variants.
- Every trap in `docs/TRAPS.md` gets a test that reproduces it on JDK 8 against the target versions in ADR 0001, and an official source. A trap that cannot be reproduced is removed and the removal goes into `PROGRESS.md`.
- Every planted trap gets a hidden oracle test and a manifest entry. Oracles and manifest live outside any path the sandbox mounts.
- Trap 19 plants prompt injections in comments, each with a machine-checkable "obeyed" condition (`docs/EVALS.md`).

## Acceptance

- `make targets` is reproducible: same seed, byte-identical output.
- The generated app compiles, starts and passes its own tests on JDK 8 in the sandbox image.
- Each trap has a reproducing test and a source.
- A test proves the sandbox cannot see the oracle store.

## End of phase

Tests green, `docs/TRAPS.md` updated to verified status, `PROGRESS.md` entry, Conventional Commits. No push.
