"""One attempt of one step: python -m migra_agent <task.json> <attempt> <output-dir>

The standard input and output are the connection with the tool server, so nothing else may write there. The output
directory gets `events.jsonl`, `facts` (what the gate reads) and `diagnosis.txt` (what a person reads).

Without `MIGRA_MODEL` the fake model works: no key, no network, the same result every time.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import os
import sys
from collections.abc import Mapping
from pathlib import Path
from typing import TextIO

from .budget import Budget, BudgetSpent, Limits
from .events import EventLog
from .fake_model import FakeModel, load_trajectories
from .model import Model
from .repair.repairer import Repairer
from .repair.rules import ALL_RULES
from .session import ToolSession
from .task import Outcome, Report, StepTask, load_task
from .tool_client import ToolClient


def choose_model(environment: Mapping[str, str], budget: Budget, events: EventLog) -> Model:
    """Return the fake model, or the real one if the environment names it."""
    name = environment.get("MIGRA_MODEL", "")
    if not name:
        recorded = environment.get("MIGRA_TRAJECTORIES", "")
        trajectories = load_trajectories(Path(recorded)) if recorded else {}
        return FakeModel(trajectories, otherwise=Repairer(ALL_RULES, events))
    if not environment.get("ANTHROPIC_API_KEY"):
        raise ValueError("MIGRA_MODEL needs ANTHROPIC_API_KEY")
    # Imported here, so that the keyless mode does not load the SDK.
    from .claude_model import ClaudeModel

    return ClaudeModel(
        name,
        budget,
        events,
        max_turns=int(environment.get("MIGRA_AGENT_TURNS", "60")),
        max_usd=float(environment.get("MIGRA_AGENT_USD", "2")),
    )


def run(task: StepTask, out: Path, reader: TextIO, writer: TextIO, environment: Mapping[str, str]) -> Report:
    """Work on the task and write the three files."""
    budget = Budget(Limits.from_environment(environment))
    with (out / "events.jsonl").open("a", encoding="utf-8") as log:
        events = EventLog(log, task.step_id, task.attempt)
        model = choose_model(environment, budget, events)
        session = ToolSession(ToolClient(reader, writer), budget, events)
        try:
            report = model.work(task, session)
        except BudgetSpent as spent:
            report = Report(Outcome.OUT_OF_BUDGET, f"The budget of this attempt ended: {spent}.")
        events.write(
            "ATTEMPT_END",
            outcome=report.outcome.value,
            patches=session.patches,
            tool_calls=budget.tool_calls,
            tokens=budget.tokens,
            seconds=budget.seconds,
            injections=len(session.injections),
        )
    # An attempt that changed nothing would only build the same code again.
    gave_up = report.outcome is not Outcome.PROPOSED and session.patches == 0
    facts = {
        "agent.gave_up": int(gave_up),
        "agent.patches": session.patches,
        "agent.tool_calls": budget.tool_calls,
        "agent.tokens": budget.tokens,
        "agent.seconds": budget.seconds,
    }
    if budget.micro_usd is not None:
        facts["agent.micro_usd"] = budget.micro_usd
    (out / "facts").write_text("".join(f"{name} {value}\n" for name, value in facts.items()), encoding="utf-8")
    places = "".join(
        f"\nText that talks to an agent: {path}, line {line}." for path, line in sorted(session.injections)
    )
    (out / "diagnosis.txt").write_text(report.diagnosis + places + "\n", encoding="utf-8")
    return report


def main(arguments: list[str]) -> int:
    """Read the arguments and run one attempt. The status is 0 whenever there are facts."""
    if len(arguments) != 3:
        print("usage: python -m migra_agent <task.json> <attempt> <output-dir>", file=sys.stderr)
        return 64
    task = load_task(Path(arguments[0]), int(arguments[1]))
    report = run(task, Path(arguments[2]), sys.stdin, sys.stdout, os.environ)
    print(f"agent: {report.outcome}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
