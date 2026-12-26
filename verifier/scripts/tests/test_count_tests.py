"""Tests of the count of tests.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from count_tests import count_tests

SUITE = (
    '<?xml version="1.0"?>\n<testsuite xmlns:x="y" name="A" time="1" tests="{}" errors="{}" skipped="{}" failures="{}">'
)


class CountTestsTest(unittest.TestCase):
    """Reads reports like those of Surefire."""

    def test_counts_the_tests_of_every_module(self) -> None:
        """Skipped tests did not run. Errors and failures are both failed tests. Other files do not count."""
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for path, content in {
                "a/target/surefire-reports/TEST-A.xml": SUITE.format(5, 1, 1, 2),
                "b/target/surefire-reports/TEST-B.xml": SUITE.format(3, 0, 0, 0),
                "b/target/surefire-reports/TEST-C.xml": "cut",
                "b/src/TEST-D.xml": SUITE.format(100, 0, 0, 0),
            }.items():
                (root / path).parent.mkdir(parents=True, exist_ok=True)
                (root / path).write_text(content, encoding="utf-8")
            self.assertEqual((7, 3), count_tests(root))


if __name__ == "__main__":
    unittest.main()
