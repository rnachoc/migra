"""The limits of one attempt: tool calls, tokens and time.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import time
from collections.abc import Callable, Mapping
from dataclasses import dataclass


class BudgetSpent(Exception):
    """A limit was reached. The attempt ends and the gate decides about what there is."""


@dataclass(frozen=True, slots=True)
class Limits:
    """How much one attempt may use."""

    tool_calls: int = 60
    tokens: int = 400_000
    seconds: int = 1800

    @classmethod
    def from_environment(cls, environment: Mapping[str, str]) -> Limits:
        """Read `MIGRA_AGENT_TOOL_CALLS`, `MIGRA_AGENT_TOKENS` and `MIGRA_AGENT_SECONDS`, if they are set."""
        values = {}
        for name in ("tool_calls", "tokens", "seconds"):
            text = environment.get(f"MIGRA_AGENT_{name.upper()}", "")
            if text:
                values[name] = _positive(name, text)
        return cls(**values)


def _positive(name: str, text: str) -> int:
    """Read a whole number above zero."""
    if not text.isascii() or not text.isdigit() or int(text) == 0:
        raise ValueError(f"the limit of {name} must be a whole number above 0")
    return int(text)


class Budget:
    """Counts what an attempt uses and stops it at a limit."""

    def __init__(self, limits: Limits, clock: Callable[[], float] = time.monotonic) -> None:
        """Start to count. The clock can be replaced in tests."""
        self._limits = limits
        self._clock = clock
        self._start = clock()
        self.tool_calls = 0
        self.tokens = 0
        # The price that the API gave. None without a model, and when a limit stopped the conversation.
        self.micro_usd: int | None = None

    @property
    def seconds(self) -> int:
        """Whole seconds since the start."""
        return int(self._clock() - self._start)

    def spend_tool_call(self) -> None:
        """Count a call before it is made, or refuse it."""
        self.check()
        if self.tool_calls >= self._limits.tool_calls:
            raise BudgetSpent("tool calls")
        self.tool_calls += 1

    def spend_tokens(self, tokens: int) -> None:
        """Count the tokens of an answer of the model. They are spent already, so the next check stops the attempt."""
        self.tokens += tokens

    def check(self) -> None:
        """Raise if the time or the tokens are used up."""
        if self.seconds >= self._limits.seconds:
            raise BudgetSpent("time")
        if self.tokens >= self._limits.tokens:
            raise BudgetSpent("tokens")
