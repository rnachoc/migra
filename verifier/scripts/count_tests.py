"""Counts the tests that Surefire ran in a built application: python count_tests.py <app-dir>

It prints two numbers: the tests that ran and the tests that failed. Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

_SUITE = re.compile(rb"<testsuite\s[^>]*>")
_NUMBER = re.compile(rb'\s(tests|errors|failures|skipped)="(\d{1,9})"')


def count_tests(app: Path) -> tuple[int, int]:
    """Return how many tests ran and how many of them failed.

    A test that was skipped did not run. The reports come from a sandbox, so they are searched and not parsed as XML.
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


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("usage: count_tests.py <app-dir>")
    print(*count_tests(Path(sys.argv[1])))
