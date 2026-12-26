# Architecture

Status: phase 14. Most of this document describes the target design. The section "What exists today" says what is built.

## The idea in one paragraph

Before Migra changes any code, it builds a safety net around the legacy application: recorded HTTP traffic with declarative normalization, and characterization tests that survive mutation testing. Then it walks a migration plan step by step. Each step runs OpenRewrite recipes first, and the agent only fixes what is still broken. After every step a deterministic gate in Java compares the old and the new system and decides the outcome. The agent can never touch the safety net, and Migra never merges.

## Modules

| Module | Language | Role | Phase |
|---|---|---|---|
| `core/` | Java 25, Spring Boot 4.2 | API, migration workflow (Temporal), declarative gate, hash-chained audit log, PR service, Kafka events through a transactional outbox, API-key roles | skeleton in 0, real in 7, PR service in 9 |
| `rewrite-worker/` | Java | Analyzer (inventory, risks, plan DAG) and OpenRewrite recipe runner | analyzer in 3, recipes in 6 |
| `verifier/` | Java | Test runs, PIT, differential replay, OSV-Scanner, performance budget, cheat checks | 4, 5, 9 |
| `observer/` | Java 8 | Runs in the JVM of the legacy application and proposes characterization tests without a model | 5 |
| `shadow/` | Java | Proxy that mirrors traffic to the old and new version, compares responses, publishes divergences to Kafka | 11 |
| `agent/` | Python 3.13 | Claude Agent SDK with Migra tools only (built-in tools disabled), plus the deterministic fake model | skeleton in 0, real in 8 |
| `sandbox/` | Docker, shell, Python, Java 25 | One image per JDK (8, 11, 17, 21, 25), the launcher, the Maven gate and the sandbox tool server | images in 0, the rest in 2 |
| `targets/` | Python (generator), Java (generated app, trap probes) | Seeded generator of the synthetic "Brisa Pedidos" app with traps and oracles; scripts for open source targets | 1 |
| `console/` | Angular | Runs, plan DAG, evidence, side-by-side behavior diffs, steps that wait for a person, agent traces | 10 |
| `mcp/` | Python | Read-only MCP server: "how is the migration going", "which steps are blocked and why" | 14 |
| `evals/` | mixed | Benchmark runner, ablations, reports | 12 |
| `console/src/replay/` | Angular | Page for GitHub Pages that goes through a recorded run, without a server | 15 |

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

1. **The sandbox.** Untrusted code and agent patches run only here. No network except the Maven gate, read-only root, non-root user, limits (ADR 0004, ADR 0009).
2. **The tool server.** The only way the agent acts. Every tool validates its input in code. The agent has no shell and no built-in tools. The server itself has no network and no Docker: it asks for builds through files, and a script on the host checks each request (ADR 0010).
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
| maven-gate | Python 3.13 (`sandbox/maven-gate`) | none | The only service a sandbox can reach: exact allowlist, step tokens, download log |
| maven-proxy | Reposilite 3.6.9 | none | Cache of Maven Central behind the gate |
| observability | grafana/otel-lgtm 0.44.0 | 3000 (Grafana), 4317, 4318 (OTLP) | Traces, metrics, logs |

Networks (ADR 0009):

```
sandbox of a run ── network of that run ── maven-gate ── maven ── maven-proxy ── egress ── Maven Central
```

The network of a run and `maven` are internal and isolated: no route outside Docker, and no address of the host. `infra` holds the other services and touches none of these.

## What exists today (phase 14)

- `core` (ADR 0015): Spring Boot 4.2.1 on Java 25. `POST /api/v1/runs` starts a run of a target that has a plan, and `GET /api/v1/runs/{id}` shows its steps, decisions and facts. A Temporal workflow walks the plan, the gate decides each step with the rules in `gate-rules.yaml`, and PostgreSQL keeps the state, the audit log and the outbox for Kafka. The gate has rules about cheats, recipes, build, tests, the goal of the step, the answers to recorded requests, the characterization tests, the mutation score, the known vulnerabilities and the latency (ADR 0017). A step is ready when its pull request is open.
- `core/step-runner.sh`: runs on the host and does the work that core asks for through files, because core has no access to Docker. `verifier/measure-step.sh` does one attempt of a step and prints its facts. `verifier/record-net.sh` records the safety net of an application before anything changes, and `verifier/check-net.sh` compares a green build with it.
- `forge`: the pull requests (ADR 0017). `forge/publish.sh` pushes the code of a step to a branch and opens a pull request with the evidence on a local Gitea. The account of Migra cannot merge, and `forge/test.sh` tries it. `core/demo.sh` shows a whole run.
- `console` (ADR 0018): an Angular application that core serves. It shows the runs, the plan as a graph, the decisions with the measured facts, the evidence of each attempt with the answers side by side, and the steps that wait for a person. It only reads.
- `shadow` (ADR 0019): a proxy that answers every client with the old version and repeats each request on the new one. It publishes the differences to Kafka and says if the new version could take over. `shadow/demo.sh` shows a trap that only the traffic of clients finds.
- `mcp` (ADR 0020): a read-only MCP server that says how a migration is going and which steps are blocked and why. `mcp/README.md` says how to use it from Claude Code.
- `core/dashboards` (ADR 0020): a Grafana dashboard with attempts, time, tokens and cost, on views of the database that hold no code.
- `core/verify-audit.sh`: checks the audit log with a program that shares no code with core.
- `agent` (ADR 0016): `agent/run-agent.sh` lets the agent work on one attempt of a step. It runs in a container without the code and without Docker, and talks to the tool server through pipes. Without a key a repairer with a short list of rules does the work. With `MIGRA_MODEL` and a key it is Claude, through the Agent SDK with the seven tools of the sandbox and no others. Each attempt has a budget, and leaves its telemetry, its facts for the gate and a diagnosis for a person. Text that talks to an agent is reported.
- `sandbox`: images for JDK 8, 11, 17, 21 and 25 and a smoke test that checks version, compilation, non-root user, read-only root and no network.
- `compose.yaml` with all seven services healthy under `make up`.
- CI: gitleaks over the full history and `make test`.
- `targets`: the trap catalogue (`targets/catalogue/traps.json`, 18 traps kept, 1 removed) with probes that reproduce each trap on JDK 8 and JDK 25 against PostgreSQL; the seeded Brisa Pedidos generator (dev and eval sets, three variants each); black-box oracles in `.data/oracle-store`, run outside the sandbox (ADR 0008).
- `sandbox/run.sh`: the launcher of every sandbox. It mounts only a workspace, refuses the oracle store, gives each run its own network with the gate, and stops a run at its limits. An isolation test and escape tests with positive controls check it.
- `sandbox/maven-gate`: the allowlist proxy in front of Reposilite, with a log line per download and step.
- `sandbox/tool-server`: the seven tools of the agent over MCP (stdio), with protected paths and the cheat checks, started by `sandbox/tool-server.sh`.
- `rewrite-worker`: the analyzer (ADR 0011). `rewrite-worker/analyze.sh` builds a copy of a legacy application on JDK 8, reads its class files, libraries and configuration on JDK 25, asks OSV-Scanner for known vulnerabilities, and writes `inventory.json` and `plan.json`. None of the three has network. Golden files over the dev variants, petclinic and jpetstore check it. 
- `rewrite-worker/recipes.sh`: the recipes of one step (ADR 0014). It runs them on a copy in the sandbox, takes the changed files into the workspace and writes `recipes.json`. The gate gives them version lists made from the allowlist, so the same recipes give the same result later.
- `evals/full-run.sh`: a run of core over a whole plan, and then the hidden oracles on every step that ended ready. `make keyless-run` does it for dev-0.
- `evals/benchmark.sh` (ADR 0021): the three ablations on the eval set, two of them on the open source targets, and the comparison with the reports in `evals/reports`. `docs/REAL-MODEL.md` says how to do it with a real model.
- `evals/recipes-only.sh`: ablation A, the plan with recipes and nothing else. Its results on the dev set are in `evals/reports/recipes-only-dev.json`.
- `verifier`: the replay of recorded traffic (ADR 0012). `verifier/replay.sh` uses a legacy application over HTTP, records every answer, checks that it is repeatable, and compares another version with the recording. It also measures the latency of both versions at the same time.
- `observer` and the filters in `verifier`: the characterization tests (ADR 0013). `verifier/characterize.sh` proposes test classes for a legacy application, and keeps the ones that compile, pass three times and raise the mutation score of PIT. The measured scores of the dev variants are in `evals/reports/mutation-score-dev.json`.

## Limitations

- Everything after phase 14 in this document is design, not code. It will change as phases land, and the ADRs record why.
- The Temporal dev server stores its state in a single file. It is fine for a local demo and not a production setup.
- Container isolation is not a virtual machine (ADR 0004).
