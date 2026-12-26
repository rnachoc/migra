# MCP server of Migra

It answers questions about a migration to a client of the Model Context Protocol, such as Claude Code or Claude Desktop. It can only read (ADR 0020).

| Tool | Question |
|---|---|
| `list_runs` | Which migrations are there? |
| `migration_status` | How is the migration going? |
| `blocked_steps` | Which steps are blocked and why? |
| `step_details` | What happened in a step, and what was measured? |

## Use it with the demo

```sh
make demo mcp-image
```

At its end the demo prints where the key that can only read is. In Claude Code, on the same machine:

```sh
claude mcp add migra -- docker run -i --rm --network migra-demo --user "$(id -u):$(id -g)" \
    -v <path of viewer.key>:/viewer.key:ro -e MIGRA_API_KEY_FILE=/viewer.key \
    -e MIGRA_URL=http://migra-demo-core:8080 migra-mcp
```

Then ask: "How is the migration going?" or "Which steps are blocked, and why?".

Claude Desktop takes the same command in `claude_desktop_config.json`. On Windows, `command` is `wsl.exe` and `docker` is its first argument.

For a core of your own, set `MIGRA_URL` to its address and make a key with `scripts/new-api-key.sh <name> VIEWER`.

## Limitations

- What the tools return goes to the model of the client: names of applications, states, counts and the hints of the rules. No code and no text of the application.
- The connection is over standard input and output only. There is no HTTP transport, so there is no server for several people.
- The model of the client writes the answer. The tools give it the facts, and it can still say something wrong about them.
