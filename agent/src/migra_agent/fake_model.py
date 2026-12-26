"""Deterministic fake model used when no API key or subscription is available.

It replays recorded trajectories: for a given step and attempt number it applies the patch that was
recorded for that attempt. When nothing was recorded, the rule-based repairer works on the step. It
never invents a patch: if no rule knows the problem, it gives up and a person gets the step.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from pathlib import Path
from types import MappingProxyType

from .model import Model
from .session import ToolSession
from .task import Outcome, Report, StepTask


@dataclass(frozen=True, slots=True)
class Proposal:
    """A patch the model proposes for one attempt of one step."""

    step_id: str
    attempt: int
    unified_diff: str
    rationale: str


class FakeModel:
    """Replays recorded proposals. Same input, same output, every time."""

    def __init__(self, trajectories: Mapping[str, Sequence[Proposal]], otherwise: Model | None = None) -> None:
        """Keep a copy that cannot change of the proposals of each step, and who works on the others."""
        self._otherwise = otherwise
        self._trajectories: Mapping[str, tuple[Proposal, ...]] = MappingProxyType(
            {step_id: tuple(proposals) for step_id, proposals in trajectories.items()}
        )

    def propose(self, step_id: str, attempt: int) -> Proposal | None:
        """Return the recorded proposal for this attempt (1-based), or None if there is none."""
        if attempt < 1:
            raise ValueError(f"attempt must be >= 1, got {attempt}")
        proposals = self._trajectories.get(step_id, ())
        if attempt > len(proposals):
            return None
        return proposals[attempt - 1]

    def work(self, task: StepTask, session: ToolSession) -> Report:
        """Apply the recorded patch, or let the repairer work if there is none."""
        proposal = self.propose(task.step_id, task.attempt)
        if proposal is not None:
            result = session.call("apply_patch", unified_diff=proposal.unified_diff)
            if result.refused:
                return Report(Outcome.GAVE_UP, "The tool server refused the recorded patch.")
            return Report(Outcome.PROPOSED, proposal.rationale)
        if self._otherwise is None:
            return Report(Outcome.GAVE_UP, "Nothing was recorded for this attempt.")
        return self._otherwise.work(task, session)


def load_trajectories(path: Path) -> dict[str, tuple[Proposal, ...]]:
    """Load recorded trajectories from a JSON file.

    Format: {"steps": {"<step_id>": [{"unified_diff": "...", "rationale": "..."}, ...]}}
    The position in the list is the attempt number, starting at 1.
    """
    document = json.loads(path.read_text(encoding="utf-8"))
    steps = document.get("steps")
    if not isinstance(steps, dict):
        raise ValueError(f"{path}: expected an object under 'steps'")

    trajectories: dict[str, tuple[Proposal, ...]] = {}
    for step_id, attempts in steps.items():
        if not isinstance(attempts, list):
            raise ValueError(f"{path}: step '{step_id}' must be a list of attempts")
        trajectories[step_id] = tuple(
            Proposal(
                step_id=step_id,
                attempt=index,
                unified_diff=_required_text(path, step_id, index, entry, "unified_diff"),
                rationale=_required_text(path, step_id, index, entry, "rationale"),
            )
            for index, entry in enumerate(attempts, start=1)
        )
    return trajectories


def _required_text(path: Path, step_id: str, attempt: int, entry: object, key: str) -> str:
    """Return a text field of a recorded attempt, or fail with the name of what is missing."""
    if not isinstance(entry, dict) or not isinstance(entry.get(key), str):
        raise ValueError(f"{path}: step '{step_id}' attempt {attempt} is missing text field '{key}'")
    return entry[key]
