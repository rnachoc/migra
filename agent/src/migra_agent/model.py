"""What the rest of the agent knows about a model.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

from typing import Protocol

from .session import ToolSession
from .task import Report, StepTask


class Model(Protocol):
    """Works on an attempt with the tools. The patches it applied are the proposal."""

    def work(self, task: StepTask, session: ToolSession) -> Report:
        """Do what is possible and say how it ended. `BudgetSpent` passes through."""
        ...
