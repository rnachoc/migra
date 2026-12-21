# Phase 3: Analyzer, inventory, risks and plan DAG

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md`, `PLAN.md` and ADR 0001 (sections 4 and 5) first. Propose the session plan and wait for approval.

## Goal

`rewrite-worker/` analyzer, deterministic, running in the JDK 8 sandbox:

- Inventory: `javax.*` usage, removed and deprecated JDK APIs (jdeps, jdeprscan), XML config, class names in strings and XML, reflection on JDK internals, dependency tree, CVEs with OSV-Scanner (decide proxy or offline mode and record it in ADR 0001).
- Risk per module.
- The migration plan as a DAG of steps, for example: build plugins, JUnit 4 to 5, Java 8 to 11 (JAXB, JAX-WS), Java 11 to 17, Spring 4 to 5.3 plus Boot 2.7 as a bridge, javax to jakarta plus Boot 4 plus Hibernate 7, Java 25, library changes (log4j 1, commons-lang 2, Joda-Time).
- Confirm which jpetstore tag builds on JDK 8 and record it.

## Acceptance

- Golden tests over the dev variants and both open source targets.
- The DAG is valid (no cycles) and its order respects every dependency.

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
