"""Tests the server with the client of the SDK, and the client of core with a small HTTP server.

Author: Ignacio Rodriguez Caro
"""

import asyncio
import json
import threading
from collections.abc import Iterator
from http.server import BaseHTTPRequestHandler, HTTPServer
from typing import Any

import pytest
from mcp import Client

from migra_mcp.core_client import CoreClient, CoreError
from migra_mcp.server import create_server

RUN_ID = "0000abcd-0000-0000-0000-000000000000"
OLD_ID = "00001234-0000-0000-0000-000000000000"


def step(name: str, status: str, depends_on: list[str], *outcomes: str, pull: int | None = None) -> dict[str, Any]:
    """Return a step as core writes it. The last decision of a step that is not done has two findings."""
    finding = {
        "rule": "tests-pass",
        "severity": "RETRY",
        "measured": True,
        "actual": 2,
        "limit": 0,
        "hint": "Some tests fail.",
    }
    unknown = finding | {"rule": "same-answers", "measured": False, "actual": None}
    return {
        "plan": {"id": name, "javaBefore": 8, "javaAfter": 8, "dependsOn": depends_on},
        "status": status,
        "decisions": [
            {
                "attempt": number,
                "outcome": outcome,
                "facts": {"tests.run": 71},
                "findings": [] if outcome == "OPEN_PR" else [finding, unknown],
                "rulesSha256": "0",
            }
            for number, outcome in enumerate(outcomes, start=1)
        ],
        "pullRequest": pull,
    }


class FakeRuns:
    """Two runs. The newest one has a step in each state that matters."""

    def list_runs(self) -> list[dict[str, Any]]:
        """Return both, the newest one first."""
        return [
            {"id": RUN_ID, "target": "synthetic-0", "status": "RUNNING", "createdAt": "2026-12-26T18:00:00Z"},
            {"id": OLD_ID, "target": "dev-0", "status": "FINISHED", "createdAt": "2026-12-25T18:00:00Z"},
        ]

    def run(self, run_id: str) -> dict[str, Any]:
        """Return one with its steps."""
        run = next((run for run in self.list_runs() if run["id"] == run_id), None)
        if run is None:
            raise CoreError("Core refused: there is no such run.")
        steps = [
            step("commons-lang-3", "READY", [], "RETRY", "OPEN_PR", pull=1),
            step("java-time", "RETRYING", [], "RETRY"),
            step("boot-2.7", "ESCALATED", [], "RETRY", "ESCALATE"),
            step("java-17", "BLOCKED", ["commons-lang-3", "boot-2.7"]),
        ]
        return {"run": run, "steps": steps if run_id == RUN_ID else steps[:1]}


def call(tool: str, **arguments: object) -> Any:
    """Call a tool as a client does. Returns its structured answer, or its error text."""

    async def talk() -> Any:
        """Open a connection for one call."""
        async with Client(create_server(FakeRuns())) as client:
            result = await client.call_tool(tool, arguments)
            return result.content[0].text if result.is_error else result.structured_content

    return asyncio.run(talk())


def test_every_tool_says_that_it_only_reads() -> None:
    """A client can let these tools run without asking."""

    async def tools() -> list[Any]:
        """Ask for the list."""
        async with Client(create_server(FakeRuns())) as client:
            return (await client.list_tools()).tools

    found = asyncio.run(tools())

    assert [tool.name for tool in found] == ["list_runs", "migration_status", "blocked_steps", "step_details"]
    assert all(tool.annotations.read_only_hint and not tool.annotations.destructive_hint for tool in found)


def test_lists_the_runs() -> None:
    """The newest one comes first."""
    assert [run["application"] for run in call("list_runs")["result"]] == ["synthetic-0", "dev-0"]


def test_says_how_the_migration_is_going() -> None:
    """Without an id it is the newest run."""
    answer = call("migration_status")

    assert answer["run_id"] == RUN_ID
    assert answer["summary"] == "1 of 4 steps passed the gate, 1 needs a person, 1 cannot start."
    assert answer["open_pull_requests"] == [{"step": "commons-lang-3", "number": 1}]
    assert answer["steps"] == {
        "in progress": ["java-time"],
        "passed the gate": ["commons-lang-3"],
        "needs a person: the attempts ran out or a rule asks for one": ["boot-2.7"],
        "cannot start: a step before it did not pass": ["java-17"],
    }
    assert call("migration_status", run_id=OLD_ID)["summary"] == "1 of 1 steps passed the gate."


def test_says_which_steps_are_blocked_and_why() -> None:
    """A step that needs a person has the rules, and one that never started has the step that it waits for."""
    escalated, blocked = call("blocked_steps")["result"]

    assert (escalated["step"], escalated["status"], escalated["attempts"]) == ("boot-2.7", "ESCALATED", 2)
    assert escalated["reasons"] == [{"rule": "tests-pass", "actual": 2.0, "limit": 0.0, "hint": "Some tests fail."}]
    assert escalated["not_measured"] == ["same-answers"]
    assert (blocked["step"], blocked["waits_for"], blocked["reasons"]) == ("java-17", ["boot-2.7"], [])


def test_describes_one_step() -> None:
    """It has the decisions in order and the last numbers."""
    answer = call("step_details", step="commons-lang-3")

    assert answer["decisions"] == ["RETRY", "OPEN_PR"]
    assert answer["last_facts"] == {"tests.run": 71.0}
    assert answer["last_reasons"] == []


@pytest.mark.parametrize(
    ("tool", "arguments", "text"),
    [
        ("step_details", {"step": "nothing"}, "no step with this name"),
        ("migration_status", {"run_id": "other"}, "there is no such run"),
    ],
)
def test_explains_a_question_without_an_answer(tool: str, arguments: dict[str, str], text: str) -> None:
    """The error is for the person who asks."""
    assert text in call(tool, **arguments)


class Core(BaseHTTPRequestHandler):
    """A core that knows one key."""

    def do_GET(self) -> None:
        """Answer with the path, or refuse the key."""
        known = self.headers["X-Api-Key"] == "the-key"
        self.send_response(200 if known else 401)
        self.end_headers()
        self.wfile.write(json.dumps([self.path] if known else {}).encode())

    def log_message(self, format: str, *args: object) -> None:
        """Say nothing."""


@pytest.fixture
def core_url() -> Iterator[str]:
    """Run the small core during a test."""
    server = HTTPServer(("127.0.0.1", 0), Core)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    yield f"http://127.0.0.1:{server.server_port}/"
    server.shutdown()
    server.server_close()


def test_reads_from_core(core_url: str) -> None:
    """The key goes in a header, and the id of a run cannot change the path."""
    client = CoreClient(core_url, "the-key")

    assert client.list_runs() == ["/api/v1/runs"]
    assert client.run(RUN_ID.upper()) == [f"/api/v1/runs/{RUN_ID}"]
    with pytest.raises(CoreError, match="UUID"):
        client.run("../status")


def test_errors_do_not_have_the_key(core_url: str) -> None:
    """A wrong key and a core that is down have their own text."""
    with pytest.raises(CoreError, match="does not know the key") as refused:
        CoreClient(core_url, "wrong-key").list_runs()
    with pytest.raises(CoreError, match="Is it running") as down:
        CoreClient("http://127.0.0.1:1", "wrong-key").list_runs()

    assert "wrong-key" not in f"{refused.value}{down.value}"
    with pytest.raises(ValueError, match="http"):
        CoreClient("file:///etc", "wrong-key")
