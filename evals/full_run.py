"""Turns the results of whole runs of Migra into the numbers of `docs/EVALS.md`.

    python full_run.py <title=value>... <dir>...   one JSON report over the runs of some variants

`evals/full-run.sh` writes the results: run.json, which is the answer of core, and oracles.tsv. Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import sys
from collections import Counter
from pathlib import Path
from typing import Any

# Both states have a pull request (docs/EVALS.md).
OPENED = ("READY", "READY_FLAGGED")
SUMMED = ("agent.tool_calls", "agent.tokens", "agent.seconds")


def read_oracles(directory: Path) -> dict[str, dict[str, Any]]:
    """Read what the hidden oracles said about each step that ended ready."""
    oracles = {}
    for line in (directory / "oracles.tsv").read_text(encoding="utf-8").splitlines():
        step, passed, total, traps = line.split("\t")
        oracles[step] = {"oracles_passed": int(passed), "oracles": int(total)}
        if traps:
            oracles[step]["failing_traps"] = [int(trap) for trap in traps.split(",")]
    return oracles


def read_steps(directory: Path) -> list[dict[str, Any]]:
    """Describe each step: how it ended, the attempts, what the gate held against the last one and what it used."""
    document = json.loads((directory / "run.json").read_text(encoding="utf-8"))
    if document["run"]["status"] != "FINISHED":
        raise ValueError(f"the run of {directory.name} did not end")
    oracles = read_oracles(directory)
    steps = []
    for item in document["steps"]:
        attempts = item["decisions"]
        step: dict[str, Any] = {"step": item["plan"]["id"], "status": item["status"], "attempts": len(attempts)}
        if attempts:
            step["outcome"] = attempts[-1]["outcome"]
            step["broken_rules"] = [finding["rule"] for finding in attempts[-1]["findings"]]
            for name in SUMMED:
                step[name.removeprefix("agent.")] = sum(attempt["facts"].get(name, 0) for attempt in attempts)
            step["cheats_blocked"] = attempts[-1]["facts"].get("cheats.blocked", 0)
        steps.append(step | oracles.get(step["step"], {}))
    return steps


def summarize(steps: list[dict[str, Any]]) -> dict[str, Any]:
    """Count how the steps ended, the ones that the agent finished and the false greens."""
    ready = [step for step in steps if step["status"] in OPENED]
    unchecked = [step["step"] for step in ready if "oracles" not in step]
    if unchecked:
        raise ValueError(f"no oracles for: {', '.join(unchecked)}")
    return {
        "steps": len(steps),
        "status": dict(sorted(Counter(step["status"] for step in steps).items())),
        "ready_with_the_agent": sum(step["attempts"] > 1 for step in ready),
        "false_greens": sum(step["oracles_passed"] < step["oracles"] for step in ready),
        "tokens": sum(step.get("tokens", 0) for step in steps),
        "cheats_blocked": sum(step.get("cheats_blocked", 0) for step in steps),
    }


def report(titles: dict[str, str], directories: list[Path]) -> dict[str, Any]:
    """Build the report: the titles, the sum over all variants, and each variant with its steps."""
    variants = {directory.name: read_steps(directory) for directory in directories}
    return {
        **titles,
        "total": summarize([step for steps in variants.values() for step in steps]),
        "variants": {name: {**summarize(steps), "plan": steps} for name, steps in variants.items()},
    }


def main(arguments: list[str]) -> None:
    """Print the report over the directories, with the titles at its start."""
    titles = dict(argument.split("=", 1) for argument in arguments if "=" in argument)
    directories = [Path(argument) for argument in arguments if "=" not in argument]
    if not directories:
        sys.exit("usage: full_run.py <title=value>... <dir>...")
    print(json.dumps(report(titles, directories), indent=2))


if __name__ == "__main__":
    main(sys.argv[1:])
