"""Turns the results of ablations A (recipes only) and B (agent alone) of `docs/EVALS.md` into numbers.

    python recipes_only.py <title=value>... <dir>...   one JSON report over the results of some variants

`evals/recipes-only.sh` writes the results: one line per step in steps.tsv. Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import csv
import json
import sys
from collections import Counter
from pathlib import Path
from typing import Any

NUMBERS = ("files", "unresolved", "tests", "oracles_passed", "oracles", "repairs", "tokens")
COLUMNS = ("step", "outcome", "reason", *NUMBERS[:5], "traps", *NUMBERS[5:])
OUTCOMES = ("green", "goal-not-reached", "red", "recipes-failed", "no-recipes", "blocked")


def read_steps(directory: Path) -> list[dict[str, Any]]:
    """Read the results of one variant, with numbers as numbers and without empty fields."""
    steps = []
    with (directory / "steps.tsv").open(encoding="utf-8", newline="") as file:
        for row in csv.DictReader(file, fieldnames=COLUMNS, delimiter="\t"):
            if row["outcome"] not in OUTCOMES:
                raise ValueError(f"unknown outcome: {row['outcome']!r}")
            step: dict[str, Any] = {name: row[name] for name in ("step", "outcome", "reason") if row[name]}
            for name in NUMBERS:
                if row[name]:
                    step[name] = int(row[name])
            if row["traps"]:
                step["failing_traps"] = sorted(int(trap) for trap in row["traps"].split(","))
            steps.append(step)
    return steps


def summarize(steps: list[dict[str, Any]]) -> dict[str, Any]:
    """Count the outcomes, and the green steps in which a hidden oracle fails."""
    outcomes = Counter(step["outcome"] for step in steps)
    # The open source targets have no oracles, so nobody knows if one of their green steps is false.
    green = [step for step in steps if step["outcome"] == "green" and "oracles" in step]
    numbers = {
        "steps": len(steps),
        "outcomes": {outcome: outcomes[outcome] for outcome in OUTCOMES if outcomes[outcome]},
    }
    if green or not outcomes["green"]:
        numbers["false_greens"] = sum(step["oracles_passed"] < step["oracles"] for step in green)
    # Only ablation B has an agent.
    if any("repairs" in step for step in steps):
        numbers |= {name: sum(step.get(name, 0) for step in steps) for name in ("repairs", "tokens")}
    return numbers


def report(titles: dict[str, str], directories: list[Path]) -> dict[str, Any]:
    """Build the report: the titles, the sum over all variants, and each variant with its steps."""
    variants = {directory.name: read_steps(directory) for directory in directories}
    total = summarize([step for steps in variants.values() for step in steps])
    return {
        **titles,
        "total": total,
        "variants": {name: {**summarize(steps), "plan": steps} for name, steps in variants.items()},
    }


def main(arguments: list[str]) -> None:
    """Print the report over the directories, with the titles at its start."""
    titles = dict(argument.split("=", 1) for argument in arguments if "=" in argument)
    directories = [Path(argument) for argument in arguments if "=" not in argument]
    if not directories:
        sys.exit("usage: recipes_only.py <title=value>... <dir>...")
    print(json.dumps(report(titles, directories), indent=2))


if __name__ == "__main__":
    main(sys.argv[1:])
