"""Runs the real SDK and its command line program against an API in this process. No key and no network.

The answers of the API are fixed, so the test is about what Migra gives to the model and not about a model.

Author: Ignacio Rodriguez Caro
"""

import io
import json
import threading
from collections.abc import Iterator
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any

import pytest
from tool_server import FakeServer, session

from migra_agent.budget import Budget, BudgetSpent, Limits
from migra_agent.claude_model import ClaudeModel, UnexpectedTools, check_tools
from migra_agent.events import EventLog
from migra_agent.session import TOOL_NAMES
from migra_agent.task import Outcome, StepTask

TASK = StepTask("java-11", "Java 8 to 11", 2, 11)


class _Api(ThreadingHTTPServer):
    """Keeps the requests and has the answers to give, one per request."""

    def __init__(self, answers: list[dict[str, Any]]) -> None:
        """Listen on a free port of this machine."""
        super().__init__(("127.0.0.1", 0), _Handler)
        self.answers = answers
        self.requests: list[dict[str, Any]] = []


class _Handler(BaseHTTPRequestHandler):
    """The part of the Messages API that the program uses."""

    server: _Api

    def do_POST(self) -> None:
        """Answer a message as a stream of events."""
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        if not self.path.startswith("/v1/messages") or "count_tokens" in self.path:
            self._send("application/json", json.dumps({"input_tokens": 1}))
            return
        if not body.get("tools"):
            self._send("text/event-stream", _stream({"type": "text", "text": "ok"}))
            return
        self.server.requests.append(body)
        used = min(len(self.server.requests), len(self.server.answers)) - 1
        self._send("text/event-stream", _stream(self.server.answers[used]))

    def do_GET(self) -> None:
        """Nothing else exists."""
        self.send_error(404)

    do_HEAD = do_GET

    def _send(self, kind: str, text: str) -> None:
        """Send a whole answer."""
        data = text.encode()
        self.send_response(200)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, format: str, *args: Any) -> None:
        """Keep the output of the tests clean."""


def _stream(block: dict[str, Any]) -> str:
    """Write one content block as the events of the API."""
    tool = block["type"] == "tool_use"
    start = {**block, "input": {}} if tool else {"type": "text", "text": ""}
    delta = (
        {"type": "input_json_delta", "partial_json": json.dumps(block["input"])}
        if tool
        else {"type": "text_delta", "text": block["text"]}
    )
    message = {
        "id": "msg_1",
        "type": "message",
        "role": "assistant",
        "model": "claude-test",
        "content": [],
        "stop_reason": None,
        "stop_sequence": None,
        "usage": {"input_tokens": 100, "output_tokens": 1},
    }
    events: list[dict[str, Any]] = [
        {"type": "message_start", "message": message},
        {"type": "content_block_start", "index": 0, "content_block": start},
        {"type": "content_block_delta", "index": 0, "delta": delta},
        {"type": "content_block_stop", "index": 0},
        {
            "type": "message_delta",
            "delta": {"stop_reason": "tool_use" if tool else "end_turn", "stop_sequence": None},
            "usage": {"output_tokens": 10},
        },
        {"type": "message_stop"},
    ]
    return "".join(f"event: {event['type']}\ndata: {json.dumps(event)}\n\n" for event in events)


def _use(number: int, tool: str, **arguments: Any) -> dict[str, Any]:
    """Return a call of one of our tools."""
    return {"type": "tool_use", "id": f"toolu_{number}", "name": f"mcp__migra__{tool}", "input": arguments}


@pytest.fixture
def api(monkeypatch: pytest.MonkeyPatch, tmp_path: Any) -> Iterator[_Api]:
    """Start the API and point the SDK at it, with an empty home directory."""
    server = _Api([{"type": "text", "text": "Nothing to do."}])
    threading.Thread(target=server.serve_forever, daemon=True).start()
    monkeypatch.setenv("ANTHROPIC_BASE_URL", f"http://127.0.0.1:{server.server_port}")
    monkeypatch.setenv("ANTHROPIC_API_KEY", "not-a-key")
    monkeypatch.setenv("CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC", "1")
    monkeypatch.setenv("HOME", str(tmp_path))
    yield server
    server.shutdown()


def _work(tools: FakeServer, limits: Limits | None = None, turns: int = 10) -> tuple[Any, str, Budget]:
    """Let the model work on the task. Returns the report, the telemetry and the budget."""
    out = io.StringIO()
    events = EventLog(out, TASK.step_id, TASK.attempt)
    tool_session = session(tools, events, limits)
    budget = tool_session._budget
    model = ClaudeModel("claude-test", budget, events, max_turns=turns, max_usd=1.0)
    return model.work(TASK, tool_session), out.getvalue(), budget


def test_the_model_gets_our_seven_tools_and_nothing_else(api: _Api) -> None:
    """Both the first message of the SDK and the request to the API are checked."""
    report, _, _ = _work(FakeServer({}))

    offered = {tool["name"] for tool in api.requests[0]["tools"]}
    assert offered == {f"mcp__migra__{name}" for name in TOOL_NAMES}
    assert report.outcome is Outcome.PROPOSED
    assert report.diagnosis == "Nothing to do."


def test_calls_reach_the_tool_server_and_the_answers_the_model(api: _Api) -> None:
    """One call, its answer in the next request, and only counts in the telemetry."""
    api.answers = [_use(1, "read_file", path="A.java"), {"type": "text", "text": "Done."}]
    tools = FakeServer({"A.java": "class Secret {}\n"})

    report, telemetry, budget = _work(tools)

    assert report.diagnosis == "Done."
    assert tools.calls == ["read_file"]
    assert "class Secret" in json.dumps(api.requests[1]["messages"])
    assert "Secret" not in telemetry
    assert budget.tokens >= 200
    assert budget.micro_usd is not None


def test_a_spent_budget_ends_the_conversation(api: _Api) -> None:
    """The model asks for tools without end. It gets one call."""
    api.answers = [_use(number, "list_files") for number in range(1, 9)]
    tools = FakeServer({})

    with pytest.raises(BudgetSpent, match="tool calls"):
        _work(tools, Limits(tool_calls=1))
    assert tools.calls == ["list_files"]


def test_the_limit_of_turns_is_a_spent_budget(api: _Api) -> None:
    """The SDK ends the conversation by itself, and the attempt ends like with any other limit."""
    api.answers = [_use(number, "list_files") for number in range(1, 9)]

    with pytest.raises(BudgetSpent):
        _work(FakeServer({}), turns=2)


def test_another_tool_stops_everything() -> None:
    """No tools at all is wrong too: then our server is missing."""
    check_tools({"tools": ["mcp__migra__read_file"]})
    for tools in ([], ["Bash"], ["mcp__migra__read_file", "WebFetch"], ["mcp__other__read_file"]):
        with pytest.raises(UnexpectedTools):
            check_tools({"tools": tools})
