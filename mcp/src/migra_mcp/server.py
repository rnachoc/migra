"""The tools. All of them only read, and say so to the client.

Author: Ignacio Rodriguez Caro
"""

from typing import Any

from mcp.server.mcpserver import MCPServer
from mcp.server.mcpserver.exceptions import ToolError
from mcp.types import ToolAnnotations

from migra_mcp import answers
from migra_mcp.core_client import CoreError, Runs

READ_ONLY = ToolAnnotations(readOnlyHint=True, destructiveHint=False, idempotentHint=True, openWorldHint=False)
INSTRUCTIONS = (
    "Migra moves old Java applications to a current version in small steps. Each step passes a gate of fixed rules "
    "before it gets a pull request, and a person merges it. These tools only read: they cannot start, approve or "
    "merge anything. Without a run_id they use the newest run."
)


def create_server(runs: Runs) -> MCPServer:
    """Create the server with its four tools."""
    server = MCPServer("migra", instructions=INSTRUCTIONS, log_level="WARNING")

    def details(run_id: str | None) -> dict[str, Any]:
        """Return a run, or the newest one."""
        try:
            if run_id is None:
                known = runs.list_runs()
                if not known:
                    raise ToolError("There is no run yet.")
                run_id = known[0]["id"]
            return runs.run(run_id)
        except CoreError as error:
            raise ToolError(str(error)) from None

    @server.tool(title="List the runs", annotations=READ_ONLY)
    def list_runs() -> list[answers.RunSummary]:
        """List the newest migrations with their application and status."""
        try:
            return [answers.summary_of(run) for run in runs.list_runs()]
        except CoreError as error:
            raise ToolError(str(error)) from None

    @server.tool(title="How is the migration going?", annotations=READ_ONLY)
    def migration_status(run_id: str | None = None) -> answers.MigrationStatus:
        """Say how a migration is going: steps by status, open pull requests and what runs now."""
        return answers.status_of(details(run_id))

    @server.tool(title="Which steps are blocked and why?", annotations=READ_ONLY)
    def blocked_steps(run_id: str | None = None) -> list[answers.BlockedStep]:
        """List the steps that need a person or cannot start, with the rules of the gate that did not hold."""
        return answers.blocked_in(details(run_id))

    @server.tool(title="What happened in a step?", annotations=READ_ONLY)
    def step_details(step: str, run_id: str | None = None) -> answers.StepDetails:
        """Return the decisions about one step of the plan, such as java-17, and what was measured."""
        found = answers.details_of(details(run_id), step)
        if found is None:
            raise ToolError("The plan has no step with this name. migration_status and blocked_steps have the names.")
        return found

    return server
