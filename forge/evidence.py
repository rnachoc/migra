"""Writes the evidence report of a pull request.

    python evidence.py <step-dir> <facts-file> <request-file> <output-dir>     writes title.txt and body.md

Every number comes from a file that a tool wrote during the attempt. What nobody measured says "not measured". Text of
the application, such as the path of a request, goes into code spans that it cannot leave. Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path
from typing import Any

MOST_LINES = 10
MOST_CHARACTERS = 200
UNKNOWN = "not measured"


def code(text: str) -> str:
    """Write a text as a code span. Without backticks and line breaks in it, it cannot end the span."""
    clean = re.sub(r"[`\s\x00-\x1f]+", " ", text).strip()
    return f"`{clean[:MOST_CHARACTERS]}`" if clean else "(empty)"


def pairs(path: Path, separator: str) -> dict[str, str]:
    """Read a file with one name and one value in each line."""
    lines = path.read_text(encoding="utf-8").splitlines() if path.is_file() else []
    return dict(line.split(separator, 1) for line in lines if separator in line)


def load(path: Path) -> dict[str, Any]:
    """Read a JSON object, or return an empty one if the file is not there."""
    return json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {}


def bullets(items: list[str]) -> list[str]:
    """Write a list, and how many more there are."""
    lines = [f"- {item}" for item in items[:MOST_LINES]]
    return [*lines, f"- and {len(items) - MOST_LINES} more"] if len(items) > MOST_LINES else lines


def millis(micros: int | None) -> str:
    """Write a time in milliseconds."""
    return UNKNOWN if micros is None else f"{micros / 1000:.1f}"


class Report:
    """The files of one attempt and the text that they become."""

    def __init__(self, step_dir: Path, facts: Path, request: Path) -> None:
        """Read everything."""
        self.facts = pairs(facts, " ")
        self.request = pairs(request, "=")
        self.attempt = int(self.request["attempt"])
        self.warnings = [name for name in self.request["warnings"].split(",") if name != "-"]
        title = str(load(step_dir / "task" / "task.json").get("title") or self.request["step"])
        self.title = re.sub(r"\s+", " ", title)
        self.recipes = load(step_dir / "recipes.json")
        self.net = load(step_dir / "net" / str(self.attempt) / "net.json")
        self.agent_dir = step_dir / "agent"

    def fact(self, name: str) -> str:
        """Return a number of the gate."""
        return self.facts.get(name, UNKNOWN)

    def checks(self) -> list[str]:
        """Write the table with what was measured before and after."""
        times = self.net.get("latency", {})
        different = f"{self.fact('replay.different')} of {self.fact('replay.compared')}"
        failed = f"{self.fact('net.tests_failed')} of {self.fact('net.tests')}"
        rows = [
            ("Tests of the application that ran", self.fact("tests.before"), self.fact("tests.run")),
            ("Tests of the application that failed", "", self.fact("tests.failed")),
            ("Recorded requests with another answer", "", different),
            ("Characterization tests that failed", "", failed),
            ("Characterization tests that no longer compile", "", self.fact("net.tests_lost")),
            ("Mutation score of the safety net, in percent", self.fact("net.mutation_score"), ""),
            ("Known vulnerabilities", self.fact("cves.before"), self.fact("cves.after")),
            (
                "95th percentile of the reads, in ms",
                millis(times.get("p95_micros_before")),
                millis(times.get("p95_micros_after")),
            ),
            ("Patches refused as cheats", "", self.fact("cheats.blocked")),
        ]
        return ["| Check | Before | After |", "|---|---|---|", *(f"| {a} | {b} | {c} |" for a, b, c in rows)]

    def agent(self) -> list[str]:
        """Say what the agent did in each attempt."""
        lines = []
        for number in range(2, self.attempt + 1):
            directory = self.agent_dir / str(number)
            facts = pairs(directory / "facts", " ")
            diagnosis = directory / "diagnosis.txt"
            said = diagnosis.read_text(encoding="utf-8").splitlines() if diagnosis.is_file() else []
            numbers = ", ".join(
                f"{facts.get('agent.' + name, UNKNOWN)} {text}"
                for name, text in (
                    ("patches", "patches"),
                    ("tool_calls", "tool calls"),
                    ("tokens", "tokens"),
                    ("seconds", "seconds"),
                )
            )
            quoted = [f"> {code(line)}" for line in said[:MOST_LINES] if line.strip()]
            lines += [f"Attempt {number}: {numbers}. In its own words:", "", *quoted, ""]
        return lines or ["The recipes were enough. No agent worked on this step.", ""]

    def advisories(self) -> list[str]:
        """Name the vulnerabilities that are new and the ones that are gone."""
        found = self.net.get("advisories", {})
        added, fixed = found.get("added", {}), found.get("fixed", [])
        if not added and not fixed:
            return []
        new = [f"new: {code(name)} in {code(', '.join(added[name]))}" for name in added]
        gone = [f"gone: {code(name)}" for name in fixed]
        return ["## Known vulnerabilities that changed", "", *bullets(new), *bullets(gone), ""]

    def warning(self) -> list[str]:
        """Say which rules the gate wants a person to look at."""
        if not self.warnings:
            return []
        said = "**Look at this first.** The gate opened this pull request with warnings:"
        return [said, "", *bullets([code(name) for name in self.warnings]), ""]

    def render(self) -> str:
        """Write the whole report."""
        files = self.recipes.get("files", [])
        recipes = [code(name) for name in self.recipes.get("recipes", [])]
        lines = [
            f"Step {code(self.request['step'])} of the migration of {code(self.request['target'])}.",
            "Migra cannot merge it (ADR 0005). You decide.",
            "",
            *self.warning(),
            "## What was checked",
            "",
            *self.checks(),
            "",
            "## What the recipes did",
            "",
            f"{len(files)} files changed. The recipes that ran:",
            "",
            *(bullets(recipes) or ["- none"]),
            "",
            "## What the agent did",
            "",
            *self.agent(),
            *self.advisories(),
            "## What this does not prove",
            "",
            "- The recorded requests and the characterization tests only see what they reach.",
            "- The latency was measured on one machine, with one client.",
            "",
            f"Run {code(self.request['run'])}, attempt {self.attempt}. The audit log has the facts of this attempt,",
            "the decision and the hash of the rules.",
        ]
        return "\n".join(lines) + "\n"


def main(step_dir: Path, facts: Path, request: Path, output: Path) -> None:
    """Write both files."""
    report = Report(step_dir, facts, request)
    (output / "title.txt").write_text(report.title + "\n", encoding="utf-8")
    (output / "body.md").write_text(report.render(), encoding="utf-8")


if __name__ == "__main__":
    if len(sys.argv) != 5:
        sys.exit("usage: evidence.py <step-dir> <facts-file> <request-file> <output-dir>")
    main(*(Path(argument) for argument in sys.argv[1:]))
