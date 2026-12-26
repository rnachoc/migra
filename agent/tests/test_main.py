"""Tests of one whole attempt, from the task to the three files.

Author: Ignacio Rodriguez Caro
"""

import json
from pathlib import Path

import pytest
from tool_server import FakeServer

from migra_agent.__main__ import choose_model, run
from migra_agent.budget import Budget, Limits
from migra_agent.fake_model import FakeModel
from migra_agent.task import Finding, Outcome, StepTask, load_task

TASK = StepTask("log4j-2", "log4j 1 to log4j 2", 2, 8)
CONFIGURATION = "log4j.rootLogger=INFO, a\nlog4j.appender.a=org.apache.log4j.ConsoleAppender\n"
LAYOUT = "log4j.appender.a.layout=org.apache.log4j.PatternLayout\n"


def _facts(out: Path) -> dict[str, int]:
    """Read the facts as the gate does."""
    lines = (out / "facts").read_text(encoding="utf-8").splitlines()
    return {name: int(value) for name, value in (line.split(" ") for line in lines)}


def test_reads_the_task_of_the_analyzer(tmp_path: Path) -> None:
    """The names of the fields are the ones of the analyzer."""
    path = tmp_path / "task.json"
    path.write_text(
        json.dumps(
            {
                "step": "log4j-2",
                "title": "t",
                "java_after": 8,
                "findings": [{"file": "a", "subject": "b"}],
            }
        ),
        encoding="utf-8",
    )

    assert load_task(path, 2) == StepTask("log4j-2", "t", 2, 8, (Finding("a", "b"),))


def test_an_attempt_that_repairs_something(tmp_path: Path) -> None:
    """The facts say what was used, and the telemetry has the end."""
    server = FakeServer({"log4j.properties": CONFIGURATION + LAYOUT})

    report = run(TASK, tmp_path, server, server, {})  # type: ignore[arg-type]

    assert report.outcome is Outcome.PROPOSED
    facts = _facts(tmp_path)
    assert (facts["agent.gave_up"], facts["agent.patches"], facts["agent.tokens"]) == (0, 1, 0)
    assert facts["agent.tool_calls"] == len(server.calls)
    last = json.loads((tmp_path / "events.jsonl").read_text(encoding="utf-8").splitlines()[-1])
    assert (last["event"], last["outcome"]) == ("ATTEMPT_END", "proposed")


def test_an_attempt_that_changes_nothing(tmp_path: Path) -> None:
    """The gate learns that another attempt makes no sense, and a person learns why."""
    server = FakeServer({"A.java": "class A {}\n"})

    run(TASK, tmp_path, server, server, {})  # type: ignore[arg-type]

    assert _facts(tmp_path)["agent.gave_up"] == 1
    assert "No rule of the repairer" in (tmp_path / "diagnosis.txt").read_text(encoding="utf-8")


def test_the_budget_ends_an_attempt(tmp_path: Path) -> None:
    """There is a report and not an error."""
    server = FakeServer({"log4j.properties": CONFIGURATION + LAYOUT})

    report = run(TASK, tmp_path, server, server, {"MIGRA_AGENT_TOOL_CALLS": "1"})  # type: ignore[arg-type]

    assert report.outcome is Outcome.OUT_OF_BUDGET
    assert _facts(tmp_path)["agent.gave_up"] == 1


def test_a_recorded_patch_comes_before_the_rules(tmp_path: Path) -> None:
    """The recording has the first attempt. The second one is for the repairer."""
    recorded = tmp_path / "recorded.json"
    diff = "diff --git a/A.java b/A.java\n--- a/A.java\n+++ b/A.java\n@@ -1 +1 @@\n-class A {}\n+class B {}\n"
    recorded.write_text(
        json.dumps({"steps": {"log4j-2": [{"unified_diff": diff, "rationale": "because"}]}}), encoding="utf-8"
    )
    server = FakeServer({"A.java": "class A {}\n"})
    task = StepTask("log4j-2", "t", 1, 8)

    report = run(task, tmp_path, server, server, {"MIGRA_TRAJECTORIES": str(recorded)})  # type: ignore[arg-type]

    assert (report.outcome, report.diagnosis) == (Outcome.PROPOSED, "because")
    assert server.files["A.java"] == "class B {}\n"


def test_works_without_a_key_unless_a_model_is_named() -> None:
    """A model without a key is a mistake to report, not a reason to use the fake one in silence."""
    budget = Budget(Limits())

    assert isinstance(choose_model({"ANTHROPIC_API_KEY": "x"}, budget, None), FakeModel)  # type: ignore[arg-type]
    with pytest.raises(ValueError, match="ANTHROPIC_API_KEY"):
        choose_model({"MIGRA_MODEL": "m"}, budget, None)  # type: ignore[arg-type]
