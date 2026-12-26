"""Compares the reports of a benchmark with the ones in the repository: python compare.py <committed dir> <new dir>

A run on another day has another date, commit and time, and the database of vulnerabilities grows. These are printed and
do not count. Every other number has to be the same. Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import sys
from collections.abc import Iterator
from pathlib import Path
from typing import Any

# What can change without a change in Migra.
FREE = ("date", "commit", "mode", "seconds", "seconds_in_all", "vulnerabilities")


def differences(old: Any, new: Any, place: str = "") -> Iterator[str]:
    """Name every place where two reports are not the same."""
    if isinstance(old, dict) and isinstance(new, dict):
        for name in dict.fromkeys([*old, *new]):
            if name not in FREE:
                yield from differences(old.get(name), new.get(name), f"{place}/{name}")
    elif isinstance(old, list) and isinstance(new, list) and len(old) == len(new):
        for number, (left, right) in enumerate(zip(old, new, strict=True)):
            yield from differences(left, right, f"{place}/{number}")
    elif old != new:
        yield f"{place}: {json.dumps(old)} in the repository, {json.dumps(new)} now"


def main(committed: Path, results: Path) -> int:
    """Compare every new report with its committed one. Returns the exit status."""
    failed = 0
    for path in sorted(results.glob("*.json")):
        new = json.loads(path.read_text(encoding="utf-8"))
        old_path = committed / path.name
        if not old_path.is_file():
            print(f"FAIL {path.stem}: there is no report in the repository")
            failed = 1
            continue
        found = list(differences(json.loads(old_path.read_text(encoding="utf-8")), new))
        print(f"{'FAIL' if found else 'ok'} {path.stem}", *found[:20], sep="\n  ")
        failed |= bool(found)
    return failed


if __name__ == "__main__":
    sys.exit(main(Path(sys.argv[1]), Path(sys.argv[2])))
