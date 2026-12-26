"""The real model, through the Claude Agent SDK, with the seven tools of the sandbox and nothing else.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import asyncio
from collections.abc import AsyncIterator
from typing import Any

from claude_agent_sdk import (
    AssistantMessage,
    ClaudeAgentOptions,
    McpSdkServerConfig,
    ResultError,
    ResultMessage,
    SdkMcpTool,
    SystemMessage,
    create_sdk_mcp_server,
    query,
)

from .budget import Budget, BudgetSpent
from .events import EventLog
from .prompt import SYSTEM_PROMPT, task_prompt
from .session import TOOL_NAMES, ToolSession
from .task import Outcome, Report, StepTask
from .tool_client import Tool, ToolServerError

SERVER = "migra"
_TOKEN_KINDS = ("input_tokens", "output_tokens", "cache_creation_input_tokens", "cache_read_input_tokens")
_MAX_DIAGNOSIS = 4000
# Seven tools fit in every request. Searching for them would add a placeholder to the list of tools.
_SDK_ENVIRONMENT = {"ENABLE_TOOL_SEARCH": "false", "CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC": "1"}


class UnexpectedTools(Exception):
    """The model was offered a tool that does not belong to Migra. Nothing is run then."""


class ClaudeModel:
    """Lets Claude work on a step until it stops or the budget ends."""

    def __init__(self, model: str, budget: Budget, events: EventLog, max_turns: int, max_usd: float) -> None:
        """Keep the name of the model and the limits that the SDK enforces by itself."""
        self._model = model
        self._budget = budget
        self._events = events
        self._max_turns = max_turns
        self._max_usd = max_usd

    def work(self, task: StepTask, session: ToolSession) -> Report:
        """Run the conversation of one attempt."""
        return asyncio.run(self._work(task, session))

    async def _work(self, task: StepTask, session: ToolSession) -> Report:
        """Read the messages of the SDK: check the tools, count the tokens and keep the last words."""
        failure: list[Exception] = []
        messages = query(prompt=_one_message(task_prompt(task)), options=self._options(session, failure))
        result: ResultMessage | None = None
        try:
            async for message in messages:
                if failure:
                    break
                if isinstance(message, SystemMessage) and message.subtype == "init":
                    check_tools(message.data)
                elif isinstance(message, AssistantMessage):
                    self._count(message)
                elif isinstance(message, ResultMessage):
                    result = message
        except ResultError:
            # The SDK raises this after the result of a conversation that a limit ended. The result says which one.
            if result is None:
                raise
        if failure:
            raise failure[0]
        return self._report(result)

    def _options(self, session: ToolSession, failure: list[Exception]) -> ClaudeAgentOptions:
        """No built-in tools, no settings of this machine, no other servers and no questions to a person."""
        return ClaudeAgentOptions(
            tools=[],
            mcp_servers={SERVER: _server(session, failure)},
            strict_mcp_config=True,
            setting_sources=[],
            allowed_tools=[_full_name(tool.name) for tool in session.tools],
            permission_mode="dontAsk",
            system_prompt=SYSTEM_PROMPT,
            model=self._model,
            max_turns=self._max_turns,
            max_budget_usd=self._max_usd,
            env=_SDK_ENVIRONMENT,
        )

    def _count(self, message: AssistantMessage) -> None:
        """Add the tokens of an answer and stop if there are too many."""
        usage = message.usage or {}
        tokens = sum(int(usage.get(kind) or 0) for kind in _TOKEN_KINDS)
        self._budget.spend_tokens(tokens)
        self._events.write("MODEL_ANSWER", tokens=tokens)
        self._budget.check()

    def _report(self, result: ResultMessage | None) -> Report:
        """Turn the end of the conversation into a report."""
        if result is None:
            return Report(Outcome.GAVE_UP, "The conversation with the model ended without a result.")
        self._budget.micro_usd = round((result.total_cost_usd or 0) * 1_000_000)
        self._events.write(
            "MODEL_END",
            turns=result.num_turns,
            micro_usd=self._budget.micro_usd,
            end=result.subtype,
        )
        if result.subtype in ("error_max_turns", "error_max_budget_usd"):
            raise BudgetSpent("turns" if result.subtype == "error_max_turns" else "money")
        if result.is_error:
            return Report(Outcome.GAVE_UP, f"The model could not work: {result.terminal_reason or result.subtype}.")
        return Report(Outcome.PROPOSED, (result.result or "The model said nothing.")[:_MAX_DIAGNOSIS])


async def _one_message(text: str) -> AsyncIterator[dict[str, Any]]:
    """Send the task as a stream of one message."""
    yield {"type": "user", "message": {"role": "user", "content": text}}


def _full_name(tool: str) -> str:
    """Return the name that the SDK gives to a tool of our server."""
    return f"mcp__{SERVER}__{tool}"


def check_tools(init: dict[str, Any]) -> None:
    """Compare the tools in the first message of the SDK with ours. ADR 0001 asks for this check in every run."""
    offered = set(init.get("tools", []))
    if not offered or not offered <= {_full_name(name) for name in TOOL_NAMES}:
        raise UnexpectedTools(f"the model would have these tools: {sorted(offered)}")


def _server(session: ToolSession, failure: list[Exception]) -> McpSdkServerConfig:
    """Offer the tools of the session to the SDK."""
    return create_sdk_mcp_server(name=SERVER, tools=[_forward(tool, session, failure) for tool in session.tools])


def _forward(tool: Tool, session: ToolSession, failure: list[Exception]) -> SdkMcpTool[Any]:
    """Make a tool that passes each call to the session. A spent budget ends the conversation."""

    async def handler(arguments: dict[str, Any]) -> dict[str, Any]:
        """Call the tool server without blocking the SDK."""
        try:
            answer = await asyncio.to_thread(session.call, tool.name, **arguments)
        except (BudgetSpent, ToolServerError) as error:
            failure.append(error)
            return _content("The attempt is over. Stop here.", True)
        return _content(answer.text, answer.refused)

    return SdkMcpTool(tool.name, tool.description, tool.input_schema, handler)


def _content(text: str, is_error: bool) -> dict[str, Any]:
    """Build the answer of a tool for the SDK."""
    return {"content": [{"type": "text", "text": text}], "is_error": is_error}
