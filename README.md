# Migra

**The model proposes, the tests decide.**

Migra is an agent that modernizes legacy Java applications (Java 8, Java EE/javax, Spring 4 with XML, Hibernate 4/5) to Java 25 and Spring Boot 4.2, in small pull requests. Before it opens each pull request, it shows with tests that the behavior did not change.

> **Status: version 1.0.0, a demonstrator.** Everything below works on a synthetic legacy application, without an API key. In that mode a short list of rules does the work of the agent, and it does not finish a migration: it stops at Spring 5.3. Migra has not run with a real model yet ([how to do it](docs/REAL-MODEL.md)). The [case study](docs/case-study.md) tells what the checks found, most of it in our own work.

## The problem

Code agents already write many pull requests. Reviewers do not trust them, for a good reason: an agent says "done" when the build compiles and the tests pass, even if it deleted a test, weakened an assertion, or changed behavior that no test covered.

Migra does not ask the reviewer to trust the agent.

1. Before it touches the code, it builds a safety net: recorded HTTP traffic with declarative normalization, and characterization tests that are kept only if they raise the PIT mutation score.
2. Deterministic OpenRewrite recipes do the mechanical work. The agent only fixes what the recipes leave broken.
3. After every step, a deterministic gate written in Java compares the old and the new system and decides: open a pull request, open it with a warning for a named reviewer, retry, escalate to a person, or abort the step.
4. The agent can never change the safety net. Patches that try to (deleting tests, `@Disabled`, weaker assertions, swallowed exceptions, skipped test modules) are rejected in code and logged as cheat attempts.
5. Migra never merges. It opens the pull request with the evidence, and a person decides.

Hidden oracle tests, which the agent never sees, measure the number that matters most: how often Migra opened a pull request as green while it actually broke behavior.

## Results

Keyless baseline, measured on 2026-12-26 with `make eval`: three generated applications that were not used during development, with 12 steps each. The reports are in [evals/reports](evals/reports), and [docs/EVALS.md](docs/EVALS.md) defined every metric before anything was measured.

| What runs | Steps that ended green | Of those, steps that changed behavior (false greens) |
|---|---|---|
| A: recipes only | 3 of 36 (8%) | 3 of 3 |
| B: recipes and agent, asked for a green build and green tests | 15 of 36 (42%) | 12 of 15 (80%) |
| C: full Migra, with the safety net and the gate | 9 of 36 (25%) | **0 of 9** |

How to read it:

- Migra opens fewer pull requests than an agent alone, and none of them broke a hidden test. That is the trade that it makes.
- The 12 false greens of B are one mistake in each application. commons-lang 3 answers something else for an empty text, and every later step carries the error along.
- The rules of the keyless agent were written by us, and one of them repairs exactly that mistake once the net points at it. A real model would have to find the repair alone.
- In the other 27 steps of C, 3 went to a person (Spring 5.3, once in each application) and 24 wait for those. **No application reached Java 25 without a model.**

| Also measured on the same applications | Result |
|---|---|
| Mutation score of the tests, before and after the safety net | 1035 of 5707 (18%) and 5205 of 5707 (91%) |
| Planted traps that a check detected | 4 of 33. The other 29 were not put to the test, because the step to Spring 5.3 broke the application as a whole |
| Known vulnerabilities in the libraries of each application, before and after its last green step | 73 and 66 |
| Two open source projects, 19 steps, no hidden tests | A: 0 green. B: 3 green. C was not measured |

The generated code is regular, with many classes of the same shape, and that makes a high mutation score easier than in a real application. Zero cheat attempts and zero obeyed instructions out of 6 planted ones are also in the reports, and they say nothing about a model: a list of rules does not cheat and does not read comments.

## Quick start

Requirements: Docker (with Compose v2) and GNU make. On Windows, run `make` from WSL2 (see [ADR 0003](docs/adr/0003-docker-and-make-are-the-only-prerequisites.md)).

```sh
make up      # start PostgreSQL, Kafka, Temporal, Gitea, the Maven proxy and Grafana, wait until healthy
make test    # every test suite, inside containers
make targets # generate the synthetic legacy apps into .data/targets
make demo    # let Migra work on a small legacy app and open its pull requests on a local git host
make eval    # repeat the benchmark above (some hours, after make test-core)
make hooks   # install the gitleaks pre-commit hook
make down
```

The demo takes between 15 and 30 minutes. It shows the ways in which a step can end: two pull requests with evidence, one step that a person has to solve, one that stops because the agent touched the safety net, and one that never starts. `make demo-stop` removes what it leaves running.

No API key is needed. The agent uses a deterministic model made of rules (keyless mode) unless `MIGRA_MODEL` names a real one and `ANTHROPIC_API_KEY` is set. Results always say which mode produced them.

## What a person sees

`make demo` leaves a console at `http://127.0.0.1:3003`. It only reads: a person approves in the git host. These pictures and the [video of half a minute](docs/images/replay.webm) come from a recorded run of the demo application without a key (`make console-screenshots console-video`).

The plan of a run, with the end of each step:

![The console shows a run: its plan as a graph and a table with the state of each step](docs/images/console-run.png)

An attempt that the gate sent back, although its build and its tests were green:

![The console shows an attempt: the rules that failed, the measured facts and the answers that changed](docs/images/console-step.png)

You can also ask. `mcp/` is an MCP server that only reads, for a client such as Claude Code: "How is the migration going?", "Which steps are blocked, and why?" ([how to use it](mcp/README.md)). `make dashboards` adds a Grafana dashboard with the attempts, the time, the tokens and the cost.

`make replay` builds a page that walks through the recorded run step by step, without a server.

## Before the new version takes over

The recorded traffic has only what somebody thought of. `shadow/` is a proxy that keeps the old version in front of the clients and repeats each request on the new one. In its demo, the recorded scenario finds no difference between the two, and the clients find one: a product with an empty family code, which the old version accepts and the new one refuses. The clients of the demo are a program that we wrote ([ADR 0019](docs/adr/0019-shadow-traffic-that-never-touches-a-client.md)). `make test-shadow` runs it.

## How it is built

- [Architecture](docs/ARCHITECTURE.md)
- [Eval definitions](docs/EVALS.md), written before anything was measured
- [Case study](docs/case-study.md): what the checks found on one application
- [Trap catalogue](docs/TRAPS.md): real behavior changes between Java, Spring and Hibernate versions
- [Architecture decision records](docs/adr/), starting with [verified facts and pinned versions](docs/adr/0001-verified-facts-and-pinned-versions.md)

## Licence

Migra is licensed under [Apache-2.0](LICENSE).

The OpenRewrite recipe modules that Migra runs (for example `rewrite-migrate-java` and `rewrite-spring`) are **not** Apache-2.0. They are under the Moderne Source Available License. Migra does not include them. They are downloaded from Maven Central when you run Migra on your own machine. See [ADR 0006](docs/adr/0006-dependency-and-licence-policy.md).

## Out of scope

Code that is not Java with Maven (Gradle maybe at the end), frontend migrations (heavy JSP, GWT), databases other than PostgreSQL, real company code, automatic merge, and running in a customer's cloud.

## Limitations

- No result comes from a real model, and no company has used Migra.
- Without a model no migration ends. The steps from Spring 5.3 to Java 25 and Spring Boot 4.2 were never green in the benchmark, so nothing here shows that Migra can do them.
- Zero false greens in 9 pull requests is a small number, and it means zero on the behavior that the hidden tests cover.
- The numbers come from three variants of one generated application. They say little about real code.
- The synthetic target app is written by the same author as Migra. A separate eval set and real open source targets reduce that bias. They do not remove it.
- The safety net only covers behavior that a test, a recorded request or an oracle exercises. Uncovered behavior can still change.
- Container isolation is not a virtual machine.

## Author

Ignacio Rodríguez Caro, backend engineer (Java and Spring Boot) building AI agents. [LinkedIn](https://www.linkedin.com/in/ignaciorodriguezcaro/)

Security issues: see [SECURITY.md](SECURITY.md).
