# Phase 14: Read-only MCP server and dashboards

Start in plan mode. Read `PROGRESS.md`, `CLAUDE.md` and ADR 0001 (section 3) first. Read the `mcp` 2.x changelog and the current MCP specification before writing code. Propose the session plan and wait for approval.

## Goal

- `mcp/`: a read-only MCP server that answers "how is the migration going?" and "which steps are blocked and why?". Only read tools, marked read-only, with no write path to Migra.
- Cost and observability dashboards in Grafana (`observability` service).

## Acceptance

- The example questions are answered from Claude Desktop or Claude Code.

## End of phase

Tests green, `PROGRESS.md` entry, Conventional Commits. No push.
