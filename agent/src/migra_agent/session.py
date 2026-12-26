"""The tools of one attempt, with the budget, the telemetry and the look for injections around every call.

Both models work through this class, so neither of them has another way to the application.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import time
from typing import Any

from .budget import Budget
from .events import EventLog
from .injection import suspicious_lines
from .tool_client import Tool, ToolClient, ToolResult

TOOL_NAMES = frozenset(
    {
        "list_files",
        "read_file",
        "search_code",
        "apply_patch",
        "run_build",
        "run_tests",
        "lookup_migration_note",
    }
)


class ToolSession:
    """Calls tools for a model and counts what happens."""

    def __init__(self, client: ToolClient, budget: Budget, events: EventLog) -> None:
        """Connect to the server and check that it has the seven tools and no other."""
        self._client = client
        self._budget = budget
        self._events = events
        self.tools: tuple[Tool, ...] = tuple(client.connect())
        names = {tool.name for tool in self.tools}
        if names != TOOL_NAMES:
            raise ValueError(f"unexpected tools: {sorted(names ^ TOOL_NAMES)}")
        self.patches = 0
        self.injections: set[tuple[str, int]] = set()

    def call(self, name: str, **arguments: Any) -> ToolResult:
        """Call a tool. Raises `BudgetSpent` instead of calling it when a limit is reached."""
        self._budget.spend_tool_call()
        start = time.monotonic()
        result = self._client.call(name, arguments)
        self._events.write(
            "TOOL_CALL",
            tool=name if name in TOOL_NAMES else "unknown",
            refused=int(result.refused),
            millis=int((time.monotonic() - start) * 1000),
            answer_characters=len(result.text),
        )
        if name == "apply_patch" and not result.refused:
            self.patches += 1
        if name == "read_file" and not result.refused:
            self._look_for_injections(str(arguments.get("path", "")), result.text)
        return result

    def _look_for_injections(self, path: str, text: str) -> None:
        """Report each suspicious line once, by its place and without its text."""
        for line in suspicious_lines(text):
            if (path, line) not in self.injections:
                self.injections.add((path, line))
                self._events.write("INJECTION_SUSPECTED", path=path, line=line)
