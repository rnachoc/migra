"""Tests of the numbers of ablation A.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path

import recipes_only


class RecipesOnlyTest(unittest.TestCase):
    """Counting steps and outcomes."""

    def setUp(self) -> None:
        """Create an empty directory."""
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)

    def write(self, path: str, content: str) -> None:
        """Write a file and the directories above it."""
        file = self.root / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(content, encoding="utf-8")

    def run_main(self, *arguments: str) -> str:
        """Run the program and return what it prints."""
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            recipes_only.main(list(arguments))
        return output.getvalue()

    def test_reports_outcomes_and_false_greens(self) -> None:
        """A green step with a failing oracle is a false green. Steps that never ran have no numbers."""
        self.write(
            "dev-0/steps.tsv",
            "log4j-2\tgreen\t\t21\t0\t67\t30\t30\t\n"
            "commons-lang-3\tgreen\t\t19\t0\t67\t28\t30\t17,3\n"
            "java-time\tred\tcompile\t1\t0\t\t\t\t\n",
        )
        self.write("dev-1/steps.tsv", "java-11\tblocked\tboot-2.7\t\t\t\t\t\t\n")
        result = json.loads(self.run_main("mode=keyless", str(self.root / "dev-0"), str(self.root / "dev-1")))

        self.assertEqual("keyless", result["mode"])
        self.assertEqual(
            {"steps": 4, "outcomes": {"green": 2, "red": 1, "blocked": 1}, "false_greens": 1}, result["total"]
        )
        plan = result["variants"]["dev-0"]["plan"]
        self.assertEqual([3, 17], plan[1]["failing_traps"])
        self.assertEqual(
            {"step": "java-time", "outcome": "red", "reason": "compile", "files": 1, "unresolved": 0}, plan[2]
        )
        self.assertEqual(
            [{"step": "java-11", "outcome": "blocked", "reason": "boot-2.7"}],
            result["variants"]["dev-1"]["plan"],
        )

    def test_ablation_b_has_what_the_agent_used(self) -> None:
        """The attempts and the tokens of the agent are two more columns, and they are added up."""
        self.write(
            "dev-0/steps.tsv",
            "java-time\tgreen\t\t1\t0\t67\t28\t30\t17\t2\t500\nboot-2.7\tred\tgave-up\t9\t0\t\t\t\t\t1\t70\n",
        )
        result = json.loads(self.run_main(str(self.root / "dev-0")))

        self.assertEqual((2, 500), tuple(result["variants"]["dev-0"]["plan"][0][it] for it in ("repairs", "tokens")))
        self.assertEqual((3, 570), (result["total"]["repairs"], result["total"]["tokens"]))

    def test_an_unknown_outcome_is_an_error(self) -> None:
        """A typo in the script must not become a step that nobody counts."""
        self.write("dev-0/steps.tsv", "java-11\tgren\t\t\t\t\t\t\t\n")
        with self.assertRaises(ValueError):
            recipes_only.main([str(self.root / "dev-0")])

    def test_wrong_arguments_give_the_usage(self) -> None:
        """Without a directory there is nothing to report."""
        with self.assertRaises(SystemExit):
            recipes_only.main([])


if __name__ == "__main__":
    unittest.main()
