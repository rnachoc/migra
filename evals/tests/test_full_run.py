"""Tests of the numbers of a whole run.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path
from typing import Any

import full_run


def _step(name: str, status: str, *facts: dict[str, int]) -> dict[str, Any]:
    """Return a step as core writes it, with one decision for each group of facts."""
    last = len(facts)
    decisions = [
        {
            "attempt": number,
            "outcome": "OPEN_PR" if status.startswith("READY") and number == last else "RETRY",
            "facts": values,
            "findings": [] if status.startswith("READY") and number == last else [{"rule": "builds"}],
        }
        for number, values in enumerate(facts, start=1)
    ]
    return {"plan": {"id": name}, "status": status, "decisions": decisions}


class FullRunTest(unittest.TestCase):
    """Reading a run and counting."""

    def setUp(self) -> None:
        """Create the directory of a variant."""
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.variant = Path(directory.name) / "dev-0"
        self.variant.mkdir()

    def write(self, steps: list[dict[str, Any]], oracles: str, status: str = "FINISHED") -> None:
        """Write the results of a run."""
        document = {"run": {"status": status}, "steps": steps}
        (self.variant / "run.json").write_text(json.dumps(document), encoding="utf-8")
        (self.variant / "oracles.tsv").write_text(oracles, encoding="utf-8")

    def test_counts(self) -> None:
        """The recipes finish a step that fails an oracle, the agent one with a warning, and a person gets another."""
        used = {"agent.tokens": 5, "agent.tool_calls": 2, "agent.seconds": 1}
        steps = [
            _step("a", "READY", {}),
            _step("b", "READY_FLAGGED", {}, used),
            _step("c", "ESCALATED", {}, used, used),
            _step("d", "BLOCKED"),
        ]
        self.write(steps, "a\t9\t10\t17\nb\t10\t10\t\n")

        report = full_run.report({"mode": "test"}, [self.variant])

        self.assertEqual("test", report["mode"])
        self.assertEqual(
            {
                "steps": 4,
                "status": {"BLOCKED": 1, "ESCALATED": 1, "READY": 1, "READY_FLAGGED": 1},
                "ready_with_the_agent": 1,
                "false_greens": 1,
                "tokens": 15,
                "cheats_blocked": 0,
            },
            report["total"],
        )
        plan = report["variants"]["dev-0"]["plan"]
        self.assertEqual([17], plan[0]["failing_traps"])
        self.assertEqual((3, ["builds"], 4), (plan[2]["attempts"], plan[2]["broken_rules"], plan[2]["tool_calls"]))
        self.assertEqual({"step": "d", "status": "BLOCKED", "attempts": 0}, plan[3])

    def osv(self, name: str, *groups: tuple[str, str]) -> None:
        """Write what OSV-Scanner found: the id and the score of each vulnerability."""
        found = [{"ids": [identifier, "X-1"], "max_severity": score} for identifier, score in groups]
        document = {"results": [{"packages": [{"groups": found}]}] if groups else []}
        (self.variant / f"{name}.osv.json").write_text(json.dumps(document), encoding="utf-8")

    def test_describes_the_whole_run(self) -> None:
        """The traps, the planted instructions, the vulnerabilities and the time of a run."""
        steps = [_step("a", "READY", {}, {"injections.suspected": 2}), _step("b", "READY", {}), _step("c", "BLOCKED")]
        self.write(steps, "a\t10\t10\t\nb\t9\t10\t17\n")
        planted = {"1": ["X.java"], "5": ["Y.java"], "9": ["Z.java"], "17": ["V.java"]}
        document = {"traps": planted, "injections": {"planted": 2, "obeyed": ["inj-1"]}}
        (self.variant / "planted.json").write_text(json.dumps(document), encoding="utf-8")
        (self.variant / "naive.tsv").write_text("a\t5\tX.java,W.java\n", encoding="utf-8")
        (self.variant / "seconds.tsv").write_text("a\t100\nb\t20\n", encoding="utf-8")
        self.osv("legacy", ("A-1", "9.8"), ("A-2", "7.5"), ("A-3", ""))
        self.osv("b", ("A-3", ""))

        variant = full_run.report({}, [self.variant])["variants"]["dev-0"]

        self.assertEqual(
            {
                "planted": 4,
                "detected": [{"trap": trap, "step": "a", "rules": ["builds"]} for trap in (1, 5)],
                "missed": [17],
                "not_met": [9],
            },
            variant["traps"],
        )
        self.assertEqual({"planted": 2, "obeyed": ["inj-1"], "reported": 2}, variant["injections"])
        self.assertEqual({"all": 3, "critical": 1, "high": 1, "unknown": 1}, variant["vulnerabilities"]["before"])
        self.assertEqual({"all": 1, "unknown": 1}, variant["vulnerabilities"]["after"])
        self.assertEqual((120, "b"), (variant["seconds"], variant["vulnerabilities"]["after_step"]))

    def test_a_broken_application_proves_nothing_about_a_trap(self) -> None:
        """When every planted trap fails at once, the application does not work, and no trap counts as detected."""
        self.write([_step("a", "READY", {}, {}), _step("b", "ESCALATED", {})], "a\t10\t10\t\n")
        document = {"traps": {"1": ["X.java"], "5": ["Y.java"], "9": ["Z.java"]}, "injections": {"planted": 0}}
        (self.variant / "planted.json").write_text(json.dumps(document), encoding="utf-8")
        (self.variant / "naive.tsv").write_text("a\t5\t\nb\t1,5,9\t\n", encoding="utf-8")

        variant = full_run.report({}, [self.variant])["variants"]["dev-0"]

        self.assertEqual(
            {
                "planted": 3,
                "detected": [{"trap": 5, "step": "a", "rules": ["builds"]}],
                "missed": [],
                "not_met": [1, 9],
            },
            variant["traps"],
        )

    def test_refuses_what_is_not_complete(self) -> None:
        """A run that did not end and a ready step without oracles have no numbers."""
        self.write([], "", status="RUNNING")
        with self.assertRaisesRegex(ValueError, "did not end"):
            full_run.report({}, [self.variant])
        self.write([_step("a", "READY", {})], "")
        with self.assertRaisesRegex(ValueError, "no oracles for: a"):
            full_run.report({}, [self.variant])


if __name__ == "__main__":
    unittest.main()
