# ADR 0020: Questions over MCP and dashboards that only read

- Status: accepted
- Date: 2026-12-26

## Context

A person who waits for a migration wants two short answers: how is it going, and which steps are blocked and why. They may ask from Claude Code or Claude Desktop. The person who pays wants to see time, tokens and cost. Both need data of core, and neither may become a way to change something.

## Decision

### The MCP server

1. `mcp/` is a Python program with four tools: `list_runs`, `migration_status`, `blocked_steps` and `step_details`. All are marked read-only, so a client can run them without asking each time.
2. The mark is only a hint. What makes it true is below it: the server calls the API of core with a key of a `VIEWER`, which core refuses for everything but reading (ADR 0015), and its client has no method that sends anything but GET.
3. The answers have ids, states, counts, measured facts and the hints of the gate rules, which are ours. Code, answers of the application, names of its tests and texts of the agent stay out. They come from an application that may have text for a model in it, and the model that reads the answer is not in a sandbox.
4. The transport is standard input and output. The client starts the server in a container that has the network of core and the file with the key, and nothing else. The key is in a file because the configuration of a client is often shared.
5. The dependency is `mcp` 2.4.1 (2026-12-21, MIT), the SDK of the protocol, checked against its release notes: `MCPServer` replaces `FastMCP` in version 2, and it speaks the specification of 2026-07-28 and the ones before. `uv.lock` pins what it brings. The calls to core use the standard library.

### The dashboards

6. The numbers are already in PostgreSQL, one row per attempt. Grafana reads them there. Metrics in Prometheus would be a second copy that can differ from the first and that forgets.
7. Anybody who can open Grafana can send SQL of their own through its data source. So the panels protect nothing, and the account does: `migra_reader` can read four views in the schema `report` and no table. The views leave out who started a run, the findings in full and the audit log.
8. `make dashboards` starts only Grafana, from the image of the `observability` service, on the database of the demo. Everybody is a viewer, there is no other account, and nobody can save.
9. The cost is a new fact, `agent.micro_usd`: what the SDK said that a conversation cost. It exists only for a conversation that came to its end. Without a model the panel says "not measured" and not zero dollars.

## Consequences

- `make test-dashboards` runs the SQL of every panel against a small database and tries to read and write what the account may not. A column that changes its name breaks the test and not the dashboard.
- `make test-run` asks the MCP server the two questions about a real run.

## Limitations

- A conversation that a limit stopped has tokens but no price, so the cost can be too low.
- The time of an attempt is the time since the decision before it. That is right only while Migra works on one attempt at a time.
- Traces and logs do not go to the collector. The dashboard has what core knows, not what happens inside a build.
- Core has no limit of requests (ADR 0015), so a client that asks in a loop can slow it down.
