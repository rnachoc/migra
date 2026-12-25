# Architecture

Status: phase 1. Most of this document describes the target design. The section "What exists today" says what is built.

## The idea in one paragraph

Before Migra changes any code, it builds a safety net around the legacy application: recorded HTTP traffic with declarative normalization, and characterization tests that survive mutation testing. Then it walks a migration plan step by step. Each step runs OpenRewrite recipes first, and the agent only fixes what is still broken. After every step a deterministic gate in Java compares the old and the new system and decides the outcome. The agent can never touch the safety net, and Migra never merges.

## Modules

| Module | Language | Role | Phase |
|---|---|---|---|
| `core/` | Java 25, Spring Boot 4.2 | API, migration workflow (Temporal), declarative gate, hash-chained audit log, PR service, Kafka events through a transactional outbox, API-key roles | skeleton in 0, real in 7 |
| `rewrite-worker/` | Java | Analyzer (inventory, risks, plan DAG) and OpenRewrite recipe runner | 3, 6 |
| `verifier/` | Java | Test runs, PIT, differential replay, OSV-Scanner, performance budget, cheat checks | 4, 5, 9 |
| `shadow/` | Java | Proxy that mirrors traffic to the old and new version, compares responses, publishes divergences to Kafka | 11 |
| `agent/` | Python 3.13 | Claude Agent SDK with Migra tools only (built-in tools disabled), plus the deterministic fake model | skeleton in 0, real in 8 |
| `sandbox/` | Docker | One image per JDK (8, 11, 17, 21, 25) and the sandbox tool server | images in 0, tools in 2 |
| `targets/` | Python (generator), Java (generated app, trap probes) | Seeded generator of the synthetic "Brisa Pedidos" app with traps and oracles; scripts for open source targets | 1 |
| `console/` | Angular | Runs, plan DAG, evidence, side-by-side behavior diffs, approval queue, agent traces | 10 |
| `mcp/` | Python | Read-only MCP server: "how is the migration going", "which steps are blocked and why" | 14 |
| `evals/` | mixed | Benchmark runner, ablations, reports | 12 |
| `replay/` | static | GitHub Pages page that replays a recorded run step by step | 15 |

## Flow of one step

```
plan DAG node
   │
   ├─ 1. OpenRewrite recipes for the step            (rewrite-worker)
   ├─ 2. build + tests in the sandbox                (sandbox, verifier)
   ├─ 3. agent fixes what is red, inside a budget    (agent, sandbox tools)
   │       every patch goes through apply_patch: protected paths and cheat patterns are rejected
   ├─ 4. gate                                        (core, verifier)
   │       compile, safety net green, replay equal after normalization,
   │       mutation score not lower, no cheat pattern, CVEs equal or fewer, p95 within budget
   └─ 5. OPEN_PR | OPEN_PR_FLAGGED | RETRY | ESCALATE | ABORT_STEP
           pull request with the evidence report in Gitea (a person merges)
```

## Trust boundaries

1. **The sandbox.** Untrusted code and agent patches run only here. No network except the Maven proxy, read-only root, non-root user, limits (ADR 0004).
2. **The tool server.** The only way the agent acts. Every tool validates its input in code. The agent has no shell and no built-in tools.
3. **Protected paths.** Safety net, recordings, normalization rules and gate configuration. Patches that touch them are rejected before they apply.
4. **The oracle store.** Hidden oracle tests and the trap manifest live outside every path the sandbox mounts.
5. **The git host.** Migra's account can open pull requests but cannot merge (ADR 0005).

## Local infrastructure (`compose.yaml`)

| Service | Image (pinned in `versions.env`) | Host port (127.0.0.1) | Purpose |
|---|---|---|---|
| postgres | postgres 18.7 | 5432 | Core data and audit log |
| kafka | apache/kafka 4.4.0 (KRaft, single node) | none | Events (outbox), shadow divergences |
| temporal | Temporal CLI dev server 1.11.0 | 8233 (UI) | Migration workflow |
| gitea | gitea 28.5.0 rootless | 3001 | Local git host for demo pull requests |
| maven-proxy | Reposilite 3.6.9 | 8081 | The only service the sandbox network can reach |
| observability | grafana/otel-lgtm 0.44.0 | 3000 (Grafana), 4317, 4318 (OTLP) | Traces, metrics, logs |

The `sandbox` network is `internal: true`: it has no route outside Docker. Only `maven-proxy` joins both networks.

## What exists today (phase 1)

- `core`: Spring Boot 4.2.1 on Java 25 with `GET /api/v1/status` and the actuator health endpoint, one unit test and one HTTP integration test.
- `agent`: the deterministic fake model that replays recorded proposals and returns nothing when nothing was recorded, with tests.
- `sandbox`: images for JDK 8, 11, 17, 21 and 25 and a smoke test that checks version, compilation, non-root user, read-only root and no network.
- `compose.yaml` with all six services healthy under `make up`.
- CI: gitleaks over the full history and `make test`.
- `targets`: the trap catalogue (`targets/catalogue/traps.json`, 18 traps kept, 1 removed) with probes that reproduce each trap on JDK 8 and JDK 25 against PostgreSQL; the seeded Brisa Pedidos generator (dev and eval sets, three variants each); black-box oracles in `.data/oracle-store`, run outside the sandbox (ADR 0008).
- `sandbox/run.sh`: the launcher that mounts only a workspace and a Maven repository copy and refuses the oracle store, with an isolation test.

## Limitations

- Everything after phase 1 in this document is design, not code. It will change as phases land, and the ADRs record why.
- The Temporal dev server stores its state in a single file. It is fine for a local demo and not a production setup.
- Container isolation is not a virtual machine (ADR 0004).
