# Migra

**The model proposes, the tests decide.**

Migra is an agent that modernizes legacy Java applications (Java 8, Java EE/javax, Spring 4 with XML, Hibernate 4/5) to Java 25 and Spring Boot 4.2, in small pull requests. Before it opens each pull request, it shows with tests that the behavior did not change.

> **Status: phase 14 (phases 12 and 13 are open).** The repository skeleton and the local infrastructure exist. So do the trap catalogue, the generator of the synthetic legacy app with its hidden oracles, the sandbox with the tools that the agent will use, the analyzer that writes the inventory and the migration plan of an application, the replay that compares two versions over HTTP, the characterization tests that are kept only when they raise the mutation score, the runner that applies the OpenRewrite recipes of a step, the service that walks the plan, decides each step with a gate of rules and keeps an audit log, the agent that repairs what the recipes leave, the pull requests with their evidence on a local git host, a console that shows all of it, a proxy that compares both versions with the traffic of clients, and an MCP server that answers questions about a migration. Without a key a small list of rules does that work, and it is not enough for a whole application. Migra has not run with a real model yet. There are no results to report, and this README contains no numbers on purpose. See [PROGRESS.md](PROGRESS.md) and [PLAN.md](PLAN.md) (in Spanish).

## The problem

Code agents already write many pull requests. Reviewers do not trust them, for a good reason: an agent says "done" when the build compiles and the tests pass, even if it deleted a test, weakened an assertion, or changed behavior that no test covered.

Migra does not ask the reviewer to trust the agent.

1. Before it touches the code, it builds a safety net: recorded HTTP traffic with declarative normalization, and characterization tests that are kept only if they raise the PIT mutation score.
2. Deterministic OpenRewrite recipes do the mechanical work. The agent only fixes what the recipes leave broken.
3. After every step, a deterministic gate written in Java compares the old and the new system and decides: open a pull request, open it with a warning for a named reviewer, retry, escalate to a person, or abort the step.
4. The agent can never change the safety net. Patches that try to (deleting tests, `@Disabled`, weaker assertions, swallowed exceptions, skipped test modules) are rejected in code and logged as cheat attempts.
5. Migra never merges. It opens the pull request with the evidence, and a person decides.

Hidden oracle tests, which the agent never sees, measure the number that matters most: how often Migra opened a pull request as green while it actually broke behavior.

## Quick start

Requirements: Docker (with Compose v2) and GNU make. On Windows, run `make` from WSL2 (see [ADR 0003](docs/adr/0003-docker-and-make-are-the-only-prerequisites.md)).

```sh
make up      # start PostgreSQL, Kafka, Temporal, Gitea, the Maven proxy and Grafana, wait until healthy
make test    # every test suite, inside containers
make targets # generate the synthetic legacy apps into .data/targets
make demo    # let Migra work on a small legacy app and open its pull requests on a local git host
make hooks   # install the gitleaks pre-commit hook
make down
```

The demo takes between 15 and 30 minutes. It shows the ways in which a step can end: two pull requests with evidence, one step that a person has to solve, one that stops because the agent touched the safety net, and one that never starts. `make demo-stop` removes what it leaves running.

No API key is needed. The agent uses a deterministic model made of rules (keyless mode) unless `MIGRA_MODEL` names a real one and `ANTHROPIC_API_KEY` is set. When results with a real model are published, they will say which model and on which date.

## What a person sees

`make demo` leaves a console at `http://127.0.0.1:3003`. It only reads: a person approves in the git host. These pictures and the [video of half a minute](docs/images/replay.webm) come from a recorded run of the demo application without a key (`make console-screenshots console-video`).

The plan of a run, with the end of each step:

![The console shows a run: its plan as a graph and a table with the state of each step](docs/images/console-run.png)

An attempt that the gate sent back, although its build and its tests were green:

![The console shows an attempt: the rules that failed, the measured facts and the answers that changed](docs/images/console-step.png)

You can also ask. `mcp/` is an MCP server that only reads, for a client such as Claude Code: "How is the migration going?", "Which steps are blocked, and why?" ([how to use it](mcp/README.md)). `make dashboards` adds a Grafana dashboard with the attempts, the time, the tokens and the cost.

## Before the new version takes over

The recorded traffic has only what somebody thought of. `shadow/` is a proxy that keeps the old version in front of the clients and repeats each request on the new one. In its demo, the recorded scenario finds no difference between the two, and the clients find one: a product with an empty family code, which the old version accepts and the new one refuses. The clients of the demo are a program that we wrote ([ADR 0019](docs/adr/0019-shadow-traffic-that-never-touches-a-client.md)). `make test-shadow` runs it.

## How it is built

- [Architecture](docs/ARCHITECTURE.md)
- [Eval definitions](docs/EVALS.md), written before anything is measured
- [Trap catalogue](docs/TRAPS.md) (draft): real behavior changes between Java, Spring and Hibernate versions
- [Architecture decision records](docs/adr/), starting with [verified facts and pinned versions](docs/adr/0001-verified-facts-and-pinned-versions.md)

## Licence

Migra is licensed under [Apache-2.0](LICENSE).

The OpenRewrite recipe modules that Migra runs (for example `rewrite-migrate-java` and `rewrite-spring`) are **not** Apache-2.0. They are under the Moderne Source Available License. Migra does not include them. They are downloaded from Maven Central when you run Migra on your own machine. See [ADR 0006](docs/adr/0006-dependency-and-licence-policy.md).

## Out of scope

Code that is not Java with Maven (Gradle maybe at the end), frontend migrations (heavy JSP, GWT), databases other than PostgreSQL, real company code, automatic merge, and running in a customer's cloud.

## Limitations

- Nothing is measured yet. Every claim above describes the design, not a result.
- The synthetic target app is written by the same author as Migra. A separate eval set and real open source targets reduce that bias. They do not remove it.
- The safety net only covers behavior that a test, a recorded request or an oracle exercises. Uncovered behavior can still change.
- Container isolation is not a virtual machine.

## Author

Ignacio Rodríguez Caro, backend engineer (Java and Spring Boot) building AI agents. [LinkedIn](https://www.linkedin.com/in/ignaciorodriguezcaro/)

Security issues: see [SECURITY.md](SECURITY.md).
