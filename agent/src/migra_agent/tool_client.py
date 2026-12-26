"""Talks to the tool server of a step: MCP as JSON lines over two streams (ADR 0010).

The agent runs in a container without the code and without Docker. `agent/run-agent.sh` connects its standard output to
the standard input of the server, and the other way round.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
from dataclasses import dataclass
from typing import Any, TextIO

PROTOCOL_VERSION = "2025-06-18"


class ToolServerError(Exception):
    """The server is gone or does not speak the protocol. It is not the fault of a patch."""


@dataclass(frozen=True, slots=True)
class Tool:
    """A tool as the server announces it."""

    name: str
    description: str
    input_schema: dict[str, Any]


@dataclass(frozen=True, slots=True)
class ToolResult:
    """What a tool answered. A refused call has a reason and a hint in its text."""

    text: str
    refused: bool


class ToolClient:
    """One connection with a tool server. One call at a time."""

    def __init__(self, reader: TextIO, writer: TextIO) -> None:
        """Keep the streams. Call `connect` before anything else."""
        self._reader = reader
        self._writer = writer
        self._last_id = 0

    def connect(self) -> list[Tool]:
        """Open the session and return the tools."""
        self._request(
            "initialize",
            {
                "protocolVersion": PROTOCOL_VERSION,
                "capabilities": {},
                "clientInfo": {"name": "migra-agent", "version": "1"},
            },
        )
        self._send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        listed = self._request("tools/list", {})
        return [Tool(tool["name"], tool.get("description", ""), tool["inputSchema"]) for tool in listed["tools"]]

    def call(self, name: str, arguments: dict[str, Any]) -> ToolResult:
        """Call a tool and wait for its answer. A build can take minutes."""
        result = self._request("tools/call", {"name": name, "arguments": arguments})
        text = "\n".join(part["text"] for part in result.get("content", []) if part.get("type") == "text")
        return ToolResult(text, bool(result.get("isError", False)))

    def _request(self, method: str, params: dict[str, Any]) -> dict[str, Any]:
        """Send a request and read until its answer comes. Notifications in between do not matter here."""
        self._last_id += 1
        self._send({"jsonrpc": "2.0", "id": self._last_id, "method": method, "params": params})
        while True:
            line = self._reader.readline()
            if not line:
                raise ToolServerError("the tool server closed the connection")
            try:
                message = json.loads(line)
            except ValueError as error:
                raise ToolServerError("the tool server sent something that is not JSON") from error
            if message.get("id") != self._last_id:
                continue
            if "result" not in message:
                raise ToolServerError(f"the tool server refused {method}")
            result: dict[str, Any] = message["result"]
            return result

    def _send(self, message: dict[str, Any]) -> None:
        """Write one message."""
        try:
            self._writer.write(json.dumps(message) + "\n")
            self._writer.flush()
        except OSError as error:
            raise ToolServerError("the tool server closed the connection") from error
