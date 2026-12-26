"""Turns the results of ablation A (recipes only, `docs/EVALS.md`) into numbers.

    python recipes_only.py tests <app-dir>                  tests that ran and tests that failed
    python recipes_only.py report <title=value>... <dir>... one JSON report over the results of some variants

`evals/recipes-only.sh` writes the results: one line per step in steps.tsv. Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import csv
import json
import re
import sys
from collections import Counter
from pathlib import Path
from typing import Any

COLUMNS = ("step", "outcome", "reason", "files", "unresolved", "tests", "oracles_passed", "oracles", "traps")
OUTCOMES = ("green", "goal-not-reached", "red", "recipes-failed", "no-recipes", "blocked")
_SUITE = re.compile(rb"<testsuite\s[^>]*>")
_NUMBER = re.compile(rb'\s(tests|errors|failures|skipped)="(\d{1,9})"')


def count_tests(app: Path) -> tuple[int, int]:
    """Return how many tests ran and how many of them failed, from the reports of Surefire.

    The files come from a sandbox, so they are searched and not parsed as XML.
    """
    ran = failed = 0
    for report in app.glob("**/target/surefire-reports/TEST-*.xml"):
        suite = _SUITE.search(report.read_bytes())
        if suite is None:
            continue
        numbers = {name: int(value) for name, value in _NUMBER.findall(suite[0])}
        ran += numbers.get(b"tests", 0) - numbers.get(b"skipped", 0)
        failed += numbers.get(b"errors", 0) + numbers.get(b"failures", 0)
    return ran, failed


def read_steps(directory: Path) -> list[dict[str, Any]]:
    """Read the results of one variant, with numbers as numbers and without empty fields."""
    steps = []
    with (directory / "steps.tsv").open(encoding="utf-8", newline="") as file:
        for row in csv.DictReader(file, fieldnames=COLUMNS, delimiter="\t"):
            if row["outcome"] not in OUTCOMES:
                raise ValueError(f"unknown outcome: {row['outcome']!r}")
            step: dict[str, Any] = {name: row[name] for name in ("step", "outcome", "reason") if row[name]}
            for name in ("files", "unresolved", "tests", "oracles_passed", "oracles"):
                if row[name]:
                    step[name] = int(row[name])
            if row["traps"]:
                step["failing_traps"] = sorted(int(trap) for trap in row["traps"].split(","))
            steps.append(step)
    return steps


def summarize(steps: list[dict[str, Any]]) -> dict[str, Any]:
    """Count the outcomes, and the green steps in which a hidden oracle fails."""
    outcomes = Counter(step["outcome"] for step in steps)
    green = [step for step in steps if step["outcome"] == "green"]
    return {
        "steps": len(steps),
        "outcomes": {outcome: outcomes[outcome] for outcome in OUTCOMES if outcomes[outcome]},
        "false_greens": sum(step["oracles_passed"] < step["oracles"] for step in green),
    }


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
    """Run one of the two commands."""
    match arguments:
        case ["tests", app]:
            print(*count_tests(Path(app)))
        case ["report", *rest] if rest:
            titles = dict(argument.split("=", 1) for argument in rest if "=" in argument)
            print(json.dumps(report(titles, [Path(argument) for argument in rest if "=" not in argument]), indent=2))
        case _:
            sys.exit("usage: recipes_only.py tests <app-dir> | report <title=value>... <dir>...")


if __name__ == "__main__":
    main(sys.argv[1:])
