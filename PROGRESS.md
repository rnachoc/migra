# Progress

Memory between sessions. Read it first. Update it at the end of every phase.

## Current state

- **Phase 0: done locally, 2026-12-21.** CI not yet confirmed: it runs after the author pushes.
- **Next: phase 1** (`prompts/01-brisa-pedidos-generator.md`).

## Phase 0 (2026-12-21)

### Done

- Facts verified on the web and recorded with sources in ADR 0001. Decisions taken:
  - Final target: Java 25 + Spring Boot 4.2.x. Open recipes reach Boot 4.0 and Hibernate 7.1; the agent does 4.0 to 4.2 and 7.1 to 7.4.
  - OpenRewrite pinned to the last Maven Central versions (plugin 6.46.1, BOM 3.38.0). Newer versions are only in an authenticated repository.
  - MSAL recipe modules used as external, non-vendored dependencies (ADR 0006, accepted by the author on 2026-12-21).
  - PIT 1.17.4 on JDK 8, 1.31.1 on JDK 17 and later.
  - Petclinic at tag `v5.3.22`. jpetstore tag to be confirmed in phase 3.
  - Temporal CLI dev server instead of the archived compose setup. `grafana/otel-lgtm` instead of a separate collector.
- ADRs 0001 to 0007.
- `CLAUDE.md`, `PLAN.md`, `README.md` (status phase 0), `docs/ARCHITECTURE.md`, `docs/EVALS.md` (definitions only), `docs/TRAPS.md` (draft, 19 traps), `prompts/01` to `prompts/15`.
- `LICENSE` (Apache-2.0, official text), `SECURITY.md`, `.gitignore` (with `private/`), `.gitattributes` (LF), `.env.example` (placeholders only).
- `versions.env`: every image pinned by tag and digest.
- `compose.yaml`: postgres, kafka, temporal, gitea, maven-proxy, observability, each with a health check, ports on 127.0.0.1 only, and an internal `sandbox` network.
- `Makefile`: `up`, `down`, `ps`, `test` (and one target per suite), `lint-ci`, `secrets-scan`, `hooks`, `agent-lock`. `demo` and `eval` fail loudly until phases 9 and 12.
- `scripts/gen-env.sh`: `make up` creates `.env` with random local passwords if it is missing.
- `core`: Spring Boot 4.2.1, Java 25, status endpoint, unit and HTTP integration tests.
- `agent`: deterministic fake model with tests, ruff, locked with uv.
- `sandbox`: Dockerfile for JDK 8, 11, 17, 21, 25 and a smoke test.
- gitleaks pre-commit hook (in Docker) and CI job over the full history. CI also runs `make test` and actionlint.

### Measured (on the author's machine: Windows 11, Docker Desktop 4.103.0, WSL2 with 12 CPUs and 15.6 GB)

- `make up`: all 6 services healthy.
- Idle memory of the stack after start: about 1.25 GB in total (observability 474 MiB, kafka 407 MiB, maven-proxy 180 MiB, gitea 94 MiB, temporal 72 MiB, postgres 25 MiB). One reading with `docker stats --no-stream`, not an average.
- `make test`: green. 56 s with warm caches; about 3 min when the local Maven repository (`.data/m2`) is empty. core: 1 unit test, 2 integration tests. agent: 7 tests and ruff. sandbox: 5 JDK images, 7 checks each.
- Negative checks done by hand: the DNS and direct-IP network checks fail when the container has network; the read-only check fails without `--read-only`; the pre-commit hook blocks a staged fake token and passes when nothing is staged that looks like a secret.
- A security review of the phase 0 files found no critical or high issues. Fixed from it: exact `uv_build` pin, pushes to `main` no longer cancel the secret scan, Maven runs as the calling user, timeout on the secrets job, unused Gitea variables removed, direct-IP network check added.

### Missing or open

- CI green: not confirmed until the author pushes.
- Phase 6 must run `rewrite:discover` against the pinned BOM and confirm every recipe name in ADR 0001 (some were inferred from file names).
- Reposilite runs but is not configured yet as a proxy with an allowlist (phase 2).
- The sandbox smoke test does not cover escape attempts through the Maven proxy, oracle mounts or the wall-clock limit (phase 2).
- `maven-proxy` joins both the `infra` and the `sandbox` networks. Phase 2 must prove it is the only bridge and that it does not forward to other `infra` services.
- Gitea starts with no admin account. Phase 9 adds a bootstrap step that creates the Migra account (no merge permission) and a human account.

### Known problems

- Calling WSL from a non-interactive shell can fail on the Docker credential helper when pulling a new image ("error getting credentials"). Pulling the pinned images once from Windows, or from an interactive WSL terminal, avoids it.
- Mockito self-attach blocked the core integration test for about 90 s inside the container. Fixed by loading Mockito as a Java agent in surefire and failsafe.
