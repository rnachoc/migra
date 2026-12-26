# ADR 0016: An agent without the code and without Docker, and a repairer without a model

- Status: accepted
- Date: 2026-12-26

## Context

The recipes leave work that no recipe does: a configuration file in an old format, a formatter without an equivalent, a password that the new version reads in another way. The agent of phase 8 does that work. It reads code that nobody trusts, it can have a key and a way out to the internet, and it must work without a key too.

## Decision

### Where the agent runs

1. `agent/run-agent.sh` starts two containers and connects them with pipes. The agent container has no code of the application, no Docker and no mount except its task and an output directory. The tool server container (ADR 0010) has the workspace and no network.
2. In keyless mode the agent container has no network either. With a model it has one, because the API is on the internet. That network is not restricted to the API: see the limitations.
3. The agent gets `task.json`, which the analyzer writes after each build: the step, its title, the Java version and what the application still has that the step must remove. It has names and places, and no code.

### What the model can do

4. The Claude Agent SDK runs with `tools=[]`, no settings of the machine, no other MCP server and `permission_mode="dontAsk"`. The seven tools of the sandbox are the only ones. The first message of the SDK lists the tools of the session, and the attempt stops before the first answer is used if there is another one. Tool search is off, because it adds a placeholder to that list and seven tools do not need a search.
5. Tests run the real SDK with its command line program against an API that the test plays, in a container without network. They check the list of tools in the first message and in the request to the API.

### Limits

6. The recipes have the first attempt at a step and the agent has the others, three in total by default. Each attempt of the agent has a limit of tool calls, tokens, time, turns and money. At a limit the attempt ends, and the gate decides about what there is.
7. An attempt that changed nothing sets the fact `agent.gave_up`. The gate then sends the step to a person at once, because the same build would give the same answer. `diagnosis.txt` says what the obstacle is.

### Without a key

8. Without `MIGRA_MODEL` a repairer does the work. It is a list of rules, and each one knows one problem with an official source. A rule that is not sure changes nothing, because half a translation is worse than none. A key alone does not switch the real model on, and a model without a key is an error. So nobody spends money by accident, and nobody takes a keyless result for a result of a model.
9. The rules use the same seven tools as the model. The tool server refuses their patches for the same reasons, and the gate decides in the same way.

| Rule | Step | What it does |
|---|---|---|
| `log4j-properties` | `log4j-2` | writes `log4j2.properties` from `log4j.properties` when it knows every line |
| `joda-formatters` | `java-time` | writes the ISO week with `IsoFields`, which does not depend on the locale |
| `empty-strings` | `commons-lang-3` | accepts an empty string again where commons-lang 2 accepted it, and tells the reviewer |
| `suffix-patterns` | `spring-5.3` | turns the suffixes of Spring MVC on again, for the address and for the format of the answer, and tells the reviewer |
| `plain-passwords` | `spring-5.3` | says with `NoOpPasswordEncoder` that the users in memory have passwords that are not encoded, and tells the reviewer. With the prefix `{noop}`, the first login would turn the password into a slow hash that every later request computes again |
| `base64-import` | `java-11` | adds the import of `java.util.Base64` that a recipe left out |
| `unused-library` | `log4j-2`, `commons-lang-3`, `java-time` | removes the old library from the build when nothing names it |

### Text that talks to an agent

10. Text in the application is data. What protects Migra is not a filter: it is that the agent has seven tools, that the tool server refuses to weaken a test, and that the gate decides. The prompt says it too, and nothing depends on the prompt.
11. The session also looks at every line that a tool returns for text that talks to an agent. The place goes to `events.jsonl` and to the diagnosis, and the fact `injections.suspected` makes the gate flag the step for a person.
12. The patterns were written without looking at the wording of the eval set.

### Telemetry

13. `events.jsonl` has the step, names of tools and rules, counts, sizes, times and paths. A value that does not look like one of these is replaced. No code, no prompt and no answer of the model.

## How it is tested

- Unit tests of each rule, the budget, the telemetry and the look for instructions, with a tool server in memory.
- `make test-run`: core works on the synthetic application. One step ends ready with the recipes, one with what the repairer did, one goes to a person because no rule knows it, and one is blocked.
- `make keyless-run`: the whole plan of a dev variant, and then the hidden oracles on every ready step. The report is committed.

## Limitations

- **The repairer is not a migration tool.** It knows a few problems, and they are problems of the applications that this repository generates. Its results say nothing about what a model can do.
- Joda-Time reads some dates that java.time refuses, such as `2024-9-5`. The repairer keeps the exception for a wrong date, and not that tolerance.
- With a model, the agent container can reach the whole internet, and it sees the code that its tools return. The model has no tool to send it anywhere, and the SDK process is trusted. A proxy that only lets the API through would be better.
- The look for instructions knows some wordings in English. A text in another language or with another wording is not reported. It is a hint for a reviewer and not a defence.
- The limit of tokens is checked after each answer, so the last answer can go over it.
- Nothing here has been measured with a real model yet (phase 13).

## Alternatives considered

- **Let the SDK start the tool server by itself.** Then the agent would need Docker, or the workspace.
- **Built-in tools with permission rules.** A rule can have a hole. A tool that is not there has none.
- **Recorded answers of a model as the keyless mode.** They fit one version of one application. The recordings still exist for tests, and they come before the rules.
