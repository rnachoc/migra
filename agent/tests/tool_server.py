"""A tool server in memory for the tests: files in a dictionary, real diffs and a build that says what a test wants.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
from typing import Any

from migra_agent.budget import Budget, Limits
from migra_agent.events import EventLog
from migra_agent.session import TOOL_NAMES, ToolSession
from migra_agent.tool_client import ToolClient


class FakeServer:
    """Both streams of a connection. A line that is written gets its answer at the next read."""

    def __init__(self, files: dict[str, str], build: str = "build: ok") -> None:
        """Start with some files."""
        self.files = dict(files)
        self.build = build
        self.names = sorted(TOOL_NAMES)
        self.calls: list[str] = []
        self._answers: list[str] = []

    def write(self, text: str) -> int:
        """Take a message of the client."""
        message = json.loads(text)
        if "id" in message:
            result = self._answer(message["method"], message["params"])
            self._answers.append(json.dumps({"jsonrpc": "2.0", "method": "notifications/message", "params": {}}))
            self._answers.append(json.dumps({"jsonrpc": "2.0", "id": message["id"], "result": result}))
        return len(text)

    def flush(self) -> None:
        """Nothing to do."""

    def readline(self) -> str:
        """Return the next answer, or the end of the stream."""
        return self._answers.pop(0) + "\n" if self._answers else ""

    def _answer(self, method: str, params: dict[str, Any]) -> dict[str, Any]:
        """Answer one request."""
        if method == "tools/list":
            schema = {"type": "object", "properties": {}}
            return {"tools": [{"name": name, "description": name, "inputSchema": schema} for name in self.names]}
        if method != "tools/call":
            return {}
        self.calls.append(params["name"])
        text, error = getattr(self, "_" + params["name"])(**params["arguments"])
        return {"content": [{"type": "text", "text": text}], "isError": error}

    def _list_files(self) -> tuple[str, bool]:
        """All the paths."""
        return "\n".join(sorted(self.files)), False

    def _read_file(self, path: str, offset: int = 1, limit: int = 3) -> tuple[str, bool]:
        """A few numbered lines, so that longer files need more than one call."""
        if path not in self.files:
            return "refused: there is no " + path, True
        lines = self.files[path].splitlines()
        if not lines:
            return path + " is empty", False
        shown = lines[offset - 1 : offset - 1 + limit]
        numbered = "".join(f"\n{number}\t{line}" for number, line in enumerate(shown, start=offset))
        return f"{path}, lines {offset} to {offset + len(shown) - 1} of {len(lines)}{numbered}", False

    def _search_code(self, text: str) -> tuple[str, bool]:
        """Every line with the text."""
        found = [
            f"{path}:{number}: {line.strip()}"
            for path, content in sorted(self.files.items())
            for number, line in enumerate(content.splitlines(), start=1)
            if text in line
        ]
        return "\n".join(found) or "nothing found", False

    def _apply_patch(self, unified_diff: str) -> tuple[str, bool]:
        """Apply a diff that fits exactly, or refuse it."""
        if "assert" in unified_diff:
            return "refused: this weakens a test", True
        for part in unified_diff.split("diff --git ")[1:]:
            self._apply_file(part)
        return "applied", False

    def _apply_file(self, part: str) -> None:
        """Apply the part of one file. Only the lines of the diff decide, with their context."""
        header, _, body = part.partition("\n")
        path = header.split(" b/")[1]
        lines = body.splitlines(keepends=True)[2:]
        old = self.files.get(path, "").splitlines(keepends=True)
        new, position = [], 0
        for line in lines:
            if line.startswith("@@"):
                start = max(int(line.split("-")[1].split(" ")[0].split(",")[0]) - 1, 0)
                new += old[position:start]
                position = start
            elif line[0] == "+":
                new.append(line[1:])
            else:
                assert old[position] == line[1:], "the diff does not fit"
                position += 1
                new += [line[1:]] if line[0] == " " else []
        new += old[position:]
        if "\n+++ /dev/null" in body:
            del self.files[path]
        else:
            self.files[path] = "".join(new)

    def _run_build(self) -> tuple[str, bool]:
        """The summary of a build."""
        return self.build, False


def session(server: FakeServer, events: EventLog, limits: Limits | None = None) -> ToolSession:
    """Connect a session to the server."""
    return ToolSession(ToolClient(server, server), Budget(limits or Limits()), events)  # type: ignore[arg-type]
