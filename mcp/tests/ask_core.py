"""Asks a real core the two questions of the documentation, over standard input and output as a client does.

    python ask_core.py   with the environment of the server. core/run-test.sh runs it and reads what it prints.

Author: Ignacio Rodriguez Caro
"""

import asyncio
import os
import sys

from mcp import Client, StdioServerParameters


async def main() -> None:
    """Print the summary of the migration and one line for each step that is blocked."""
    settings = {name: os.environ[name] for name in ("MIGRA_URL", "MIGRA_API_KEY_FILE")}
    async with Client(StdioServerParameters(command=sys.executable, args=["-m", "migra_mcp"], env=settings)) as client:
        status = await client.call_tool("migration_status", {})
        blocked = await client.call_tool("blocked_steps", {})
    for answer in (status, blocked):
        if answer.is_error:
            sys.exit(f"the server answered: {answer.content}")
    print(status.structured_content["summary"])
    for step in blocked.structured_content["result"]:
        rules = ",".join(reason["rule"] for reason in step["reasons"])
        print(step["step"], step["status"], rules or "-", ",".join(step["waits_for"]) or "-")


if __name__ == "__main__":
    asyncio.run(main())
