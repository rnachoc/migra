"""Turns what core knows about a run into short answers.

They have ids, states, counts and the hints of the gate rules. Code, answers of the application and texts of the agent
stay out: they come from the application that is migrated, and a text in there could try to give orders to the model
that reads this.

Author: Ignacio Rodriguez Caro
"""

from typing import Any

from pydantic import BaseModel, Field

DONE = {"READY", "READY_FLAGGED"}
NEEDS_A_PERSON = {"ESCALATED", "ABORTED"}
# What each status of core means for somebody who does not know Migra.
MEANING = {
    "WAITING": "not started",
    "RETRYING": "in progress",
    "READY": "passed the gate",
    "READY_FLAGGED": "passed the gate with a warning for the reviewer",
    "ESCALATED": "needs a person: the attempts ran out or a rule asks for one",
    "ABORTED": "needs a person: a rule without a second chance stopped it",
    "BLOCKED": "cannot start: a step before it did not pass",
}
NOT_MEASURED = "Rules that nobody could check. They did not fail and did not pass"


class RunSummary(BaseModel):
    """One run in a list."""

    run_id: str
    application: str
    status: str = Field(description="RUNNING, FINISHED or FAILED")
    started_at: str


class PullRequest(BaseModel):
    """A pull request that a person can merge."""

    step: str
    number: int = Field(description="Its number in the git host, not a count")


class MigrationStatus(BaseModel):
    """How a migration is going."""

    run_id: str
    application: str
    status: str
    summary: str
    steps: dict[str, list[str]] = Field(description="Where each step is")
    open_pull_requests: list[PullRequest]


class Reason(BaseModel):
    """A rule of the gate that was measured in the last attempt and did not hold."""

    rule: str
    actual: float | None
    limit: float | None
    hint: str


class BlockedStep(BaseModel):
    """A step that does not go on by itself."""

    step: str
    status: str
    why: str
    waits_for: list[str] = Field(description="Steps before it that are not done")
    attempts: int
    reasons: list[Reason]
    not_measured: list[str] = Field(description=NOT_MEASURED)


class StepDetails(BaseModel):
    """What happened in one step."""

    step: str
    status: str
    java_before: int
    java_after: int
    depends_on: list[str]
    pull_request: int | None
    decisions: list[str] = Field(description="What the gate decided about each attempt, in order")
    last_reasons: list[Reason]
    last_not_measured: list[str] = Field(description=NOT_MEASURED)
    last_facts: dict[str, float] = Field(description="What was measured in the last attempt")


def summary_of(run: dict[str, Any]) -> RunSummary:
    """Return one line of the list of runs."""
    return RunSummary(run_id=run["id"], application=run["target"], status=run["status"], started_at=run["createdAt"])


def status_of(details: dict[str, Any]) -> MigrationStatus:
    """Say how a migration is going."""
    run, steps = details["run"], details["steps"]
    names: dict[str, list[str]] = {}
    for step in steps:
        names.setdefault(step["status"], []).append(step["plan"]["id"])
    done = sum(len(names.get(status, [])) for status in DONE)
    people = sum(len(names.get(status, [])) for status in NEEDS_A_PERSON)
    text = f"{done} of {len(steps)} steps passed the gate"
    if people:
        text += f", {people} need{'s' if people == 1 else ''} a person"
    if "BLOCKED" in names:
        text += f", {len(names['BLOCKED'])} cannot start"
    return MigrationStatus(
        run_id=run["id"],
        application=run["target"],
        status=run["status"],
        summary=text + ".",
        steps={meaning: names[status] for status, meaning in MEANING.items() if status in names},
        open_pull_requests=[
            PullRequest(step=step["plan"]["id"], number=step["pullRequest"]) for step in steps if step["pullRequest"]
        ],
    )


def blocked_in(details: dict[str, Any]) -> list[BlockedStep]:
    """Return the steps that do not go on by themselves, in the order of the plan."""
    states = {step["plan"]["id"]: step["status"] for step in details["steps"]}
    return [
        BlockedStep(
            step=step["plan"]["id"],
            status=step["status"],
            why=_why(step),
            waits_for=[name for name in step["plan"]["dependsOn"] if states.get(name) not in DONE],
            attempts=len(step["decisions"]),
            reasons=_last_reasons(step),
            not_measured=_last_not_measured(step),
        )
        for step in details["steps"]
        if step["status"] in NEEDS_A_PERSON | {"BLOCKED"}
    ]


def details_of(details: dict[str, Any], name: str) -> StepDetails | None:
    """Return one step, or None if the plan does not have it."""
    step = next((step for step in details["steps"] if step["plan"]["id"] == name), None)
    if step is None:
        return None
    plan = step["plan"]
    return StepDetails(
        step=name,
        status=step["status"],
        java_before=plan["javaBefore"],
        java_after=plan["javaAfter"],
        depends_on=plan["dependsOn"],
        pull_request=step["pullRequest"],
        decisions=[decision["outcome"] for decision in step["decisions"]],
        last_reasons=_last_reasons(step),
        last_not_measured=_last_not_measured(step),
        last_facts=step["decisions"][-1]["facts"] if step["decisions"] else {},
    )


def _why(step: dict[str, Any]) -> str:
    """Say in one sentence why a step does not go on."""
    if step["status"] == "BLOCKED":
        return "A step before it did not pass the gate, so it never started."
    if step["status"] == "ABORTED":
        return "The gate stopped it at once, because a rule that has no second chance did not hold."
    if step["decisions"] and step["decisions"][-1]["outcome"] in ("OPEN_PR", "OPEN_PR_FLAGGED"):
        return "It passed the gate, but its pull request could not be opened."
    return "The attempts ran out or a rule asks for a person."


def _last_findings(step: dict[str, Any]) -> list[dict[str, Any]]:
    """Return what the gate wrote about the last attempt."""
    return step["decisions"][-1]["findings"] if step["decisions"] else []


def _last_reasons(step: dict[str, Any]) -> list[Reason]:
    """Return the rules that were measured in the last attempt and did not hold."""
    return [
        Reason(rule=it["rule"], actual=it["actual"], limit=it["limit"], hint=it["hint"])
        for it in _last_findings(step)
        if it["measured"]
    ]


def _last_not_measured(step: dict[str, Any]) -> list[str]:
    """Return the rules that nobody could check in the last attempt, for example because nothing was built."""
    return [it["rule"] for it in _last_findings(step) if not it["measured"]]
