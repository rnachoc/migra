"""Collects what is behind the numbers of one attempt, for the console: python evidence.py <step-dir> <attempt>

It prints one JSON object. The answers before and after are here for a person. The agent never gets them (ADR 0017).
Lists and texts are cut, so that one bad attempt cannot fill the disk or the browser. Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import sys
from pathlib import Path
from typing import Any

MOST_ITEMS = 200
MOST_CHARACTERS = 2000


def _load(path: Path) -> dict[str, Any]:
    """Read a JSON object, or return an empty one if a tool did not leave it."""
    return json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {}


def _lines(path: Path) -> list[str]:
    """Read the lines of a text that may not be there."""
    return path.read_text(encoding="utf-8").splitlines()[:MOST_ITEMS] if path.is_file() else []


def _short(text: str | None) -> str | None:
    """Cut a long text and say so."""
    if text is None or len(text) <= MOST_CHARACTERS:
        return text
    return f"{text[:MOST_CHARACTERS]} (cut, {len(text)} characters)"


def _event(line: str) -> dict[str, Any]:
    """Read an event of the agent. Only plain values can be shown."""
    return {name: value for name, value in json.loads(line).items() if not isinstance(value, dict | list)}


def collect(step: Path, attempt: int) -> dict[str, Any]:
    """Put the files of an attempt together. What is not there is empty."""
    recipes = _load(step / "recipes.json")
    net = step / "net" / str(attempt)
    summary = _load(net / "net.json")
    tests, advisories = summary.get("tests", {}), summary.get("advisories", {})
    agent = step / "agent" / str(attempt)
    return {
        "recipes": recipes.get("recipes", [])[:MOST_ITEMS],
        "files": [it["path"] for it in recipes.get("files", [])][:MOST_ITEMS],
        "answers": [
            {
                "request": _short(f"{it['method']} {it['path']}"),
                "differences": [
                    {"where": d["where"], "before": _short(d["expected"]), "after": _short(d["actual"])}
                    for d in it["differences"][:MOST_ITEMS]
                ],
            }
            for it in _load(net / "answers.json").get("differences", [])[:MOST_ITEMS]
        ],
        "testsFailed": tests.get("failed", [])[:MOST_ITEMS],
        "testsLost": tests.get("lost", [])[:MOST_ITEMS],
        "advisoriesAdded": [
            f"{name} in {', '.join(libraries)}" for name, libraries in advisories.get("added", {}).items()
        ][:MOST_ITEMS],
        "advisoriesFixed": advisories.get("fixed", [])[:MOST_ITEMS],
        "agent": [_event(line) for line in _lines(agent / "events.jsonl")],
        "diagnosis": [_short(line) for line in _lines(agent / "diagnosis.txt")],
    }


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("usage: evidence.py <step-dir> <attempt>")
    json.dump(collect(Path(sys.argv[1]), int(sys.argv[2])), sys.stdout)
