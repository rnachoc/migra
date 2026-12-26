"""What the agent is asked to do in one attempt, and what it says when it is done.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
from dataclasses import dataclass
from enum import StrEnum
from pathlib import Path
from typing import Any


@dataclass(frozen=True, slots=True)
class Finding:
    """One thing of the legacy application that the analyzer still sees and that this step has to remove."""

    file: str
    subject: str


@dataclass(frozen=True, slots=True)
class StepTask:
    """One attempt of one step of the plan."""

    step_id: str
    title: str
    attempt: int
    java_after: int
    findings: tuple[Finding, ...] = ()


class Outcome(StrEnum):
    """How the work of the agent ended. None of them says that the step is good: the gate does that (ADR 0002)."""

    PROPOSED = "proposed"
    GAVE_UP = "gave_up"
    OUT_OF_BUDGET = "out_of_budget"


@dataclass(frozen=True, slots=True)
class Report:
    """The end of an attempt. The diagnosis is for the person who gets the step if it escalates."""

    outcome: Outcome
    diagnosis: str


def load_task(path: Path, attempt: int) -> StepTask:
    """Read a task that the analyzer wrote after the last build (`StepTask` in rewrite-worker)."""
    document: dict[str, Any] = json.loads(path.read_text(encoding="utf-8"))
    findings = tuple(Finding(str(entry["file"]), str(entry["subject"])) for entry in document["findings"])
    return StepTask(
        step_id=str(document["step"]),
        title=str(document["title"]),
        attempt=attempt,
        java_after=int(document["java_after"]),
        findings=findings,
    )
