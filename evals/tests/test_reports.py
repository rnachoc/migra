"""Tests of the comparison with the committed reports and of the sum of the mutation scores.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path

import compare
import mutation_score


class CompareTest(unittest.TestCase):
    """What counts as another result."""

    def test_ignores_the_day_and_the_time(self) -> None:
        """Another date, commit and time are the same result. Another number is not."""
        old = {"date": "a", "total": {"steps": 3, "seconds": 5}, "plan": [{"step": "a"}, {"step": "b"}]}
        self.assertEqual([], list(compare.differences(old, {**old, "date": "b", "total": {"steps": 3, "seconds": 9}})))
        new = {**old, "total": {"steps": 4}, "plan": [{"step": "a"}, {"step": "c", "tests": 1}]}
        self.assertEqual(
            [
                "/total/steps: 3 in the repository, 4 now",
                '/plan/1/step: "b" in the repository, "c" now',
                "/plan/1/tests: null in the repository, 1 now",
            ],
            list(compare.differences(old, new)),
        )

    def test_needs_a_committed_report(self) -> None:
        """A new report without an old one fails, and an equal one does not."""
        with tempfile.TemporaryDirectory() as name:
            old, new = Path(name) / "old", Path(name) / "new"
            old.mkdir()
            new.mkdir()
            (new / "a.json").write_text('{"steps": 1}', encoding="utf-8")
            with contextlib.redirect_stdout(io.StringIO()) as out:
                self.assertEqual(1, compare.main(old, new))
                (old / "a.json").write_text('{"steps": 1}', encoding="utf-8")
                self.assertEqual(0, compare.main(old, new))
            self.assertIn("ok a", out.getvalue())


class MutationScoreTest(unittest.TestCase):
    """The score of a whole set."""

    def test_adds_before_it_divides(self) -> None:
        """A big variant counts more than a small one."""
        small = {"before": {"mutants": 10, "detected": 10}, "after": {"mutants": 10, "detected": 10}}
        big = {"before": {"mutants": 90, "detected": 10}, "after": {"mutants": 90, "detected": 80}}
        with tempfile.TemporaryDirectory() as name:
            for variant, report in (("eval-0", small), ("eval-1", big)):
                (Path(name) / variant).mkdir()
                (Path(name) / variant / "report.json").write_text(json.dumps(report), encoding="utf-8")
            with contextlib.redirect_stdout(io.StringIO()) as out:
                mutation_score.main(["set=eval", f"{name}/eval-0", f"{name}/eval-1"])
        report = json.loads(out.getvalue())
        self.assertEqual("eval", report["set"])
        self.assertEqual({"mutants": 100, "detected": 20, "percent": 20.0}, report["total"]["before"])
        self.assertEqual(90.0, report["total"]["after"]["percent"])


if __name__ == "__main__":
    unittest.main()
