"""Puts the mutation scores of some variants in one report (`docs/EVALS.md`, mutation score).

    python mutation_score.py <title=value>... <dir>...

Each directory has the report.json that `verifier/characterize.sh` wrote. Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import sys
from pathlib import Path
from typing import Any


def total(variants: dict[str, dict[str, Any]]) -> dict[str, Any]:
    """Add the changes of all variants and calculate the score again. An average of percentages is another number."""
    numbers: dict[str, Any] = {}
    for moment in ("before", "after"):
        mutants = sum(variant[moment]["mutants"] for variant in variants.values())
        detected = sum(variant[moment]["detected"] for variant in variants.values())
        percent = round(100 * detected / mutants, 1) if mutants else 0.0
        numbers[moment] = {"mutants": mutants, "detected": detected, "percent": percent}
    return numbers


def main(arguments: list[str]) -> None:
    """Print the report over the directories, with the titles at its start."""
    titles = dict(argument.split("=", 1) for argument in arguments if "=" in argument)
    directories = [Path(argument) for argument in arguments if "=" not in argument]
    if not directories:
        sys.exit("usage: mutation_score.py <title=value>... <dir>...")
    variants = {it.name: json.loads((it / "report.json").read_text(encoding="utf-8")) for it in directories}
    print(json.dumps({**titles, "total": total(variants), "variants": variants}, indent=2))


if __name__ == "__main__":
    main(sys.argv[1:])
