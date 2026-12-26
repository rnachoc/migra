"""Applies the rules of a step until nothing changes, and builds after that.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

from collections.abc import Sequence

from ..events import EventLog
from ..session import ToolSession
from ..task import Outcome, Report, StepTask
from .rule import Rule
from .workspace import Workspace

_MAX_ROUNDS = 5
_FINDINGS_IN_DIAGNOSIS = 5


class Repairer:
    """A model without a model. It repairs what it knows and says so when it knows nothing."""

    def __init__(self, rules: Sequence[Rule], events: EventLog) -> None:
        """Keep the rules in the order in which they run."""
        self._rules = tuple(rules)
        self._events = events

    def work(self, task: StepTask, session: ToolSession) -> Report:
        """Repair, build, and repeat while a rule still finds something."""
        rules = [rule for rule in self._rules if task.step_id in rule.steps]
        applied: list[Rule] = []
        summary = ""
        for _ in range(_MAX_ROUNDS):
            useful = self._apply(rules, Workspace(session))
            if not useful:
                break
            applied += useful
            summary = session.call("run_build").text.partition("\n")[0]
        if not applied:
            return Report(Outcome.GAVE_UP, _nothing_known(task, len(rules)))
        names = ", ".join(dict.fromkeys(rule.name for rule in applied))
        remarks = "".join(f" {remark}" for remark in dict.fromkeys(rule.remark for rule in applied) if remark)
        return Report(Outcome.PROPOSED, f"Rules applied: {names}. The last build said: {summary}.{remarks}")

    def _apply(self, rules: Sequence[Rule], workspace: Workspace) -> list[Rule]:
        """Run each rule once and return those whose patch was accepted."""
        applied = []
        for rule in rules:
            change = rule.repair(workspace)
            if not change:
                continue
            result = workspace.apply(change.before, change.after)
            self._events.write("RULE", rule=rule.name, files=len(change.after), refused=int(result.refused))
            if not result.refused:
                applied.append(rule)
        return applied


def _nothing_known(task: StepTask, rules: int) -> str:
    """Explain to a person why nothing was changed."""
    text = f"No rule of the repairer changes anything in the step {task.step_id} ({rules} rules know this step)."
    if task.findings:
        shown = "; ".join(f"{finding.subject} in {finding.file}" for finding in task.findings[:_FINDINGS_IN_DIAGNOSIS])
        more = len(task.findings) - _FINDINGS_IN_DIAGNOSIS
        text += f" The analyzer still finds: {shown}" + (f" and {more} more." if more > 0 else ".")
    return text
