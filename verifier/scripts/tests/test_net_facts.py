"""Tests of the facts of the safety net.

Author: Ignacio Rodriguez Caro
"""

import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path
from typing import Any

import net_facts

ANSWERS = {
    "requests": 9,
    "compared": 8,
    "different": 1,
    "differences": [
        {
            "id": "r7",
            "method": "GET",
            "path": "/orders.json",
            "differences": [{"where": "status", "before": "200", "after": "404"}],
        }
    ],
}


def _scan(*found: tuple[str, str]) -> dict[str, Any]:
    """Return a report of OSV-Scanner with some advisories: the library and the identifier."""
    packages = [
        {"package": {"name": name, "version": "1"}, "groups": [{"ids": [advisory, "ZZZ-9"]}]}
        for name, advisory in found
    ]
    return {"results": [{"packages": packages}]}


class NetFactsTest(unittest.TestCase):
    """Runs the script on a directory like the one of `check-net.sh`."""

    def setUp(self) -> None:
        """Create the directory with a net where every check found something."""
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.net = Path(directory.name)
        for name in ("tests", "osv-legacy", "osv-new"):
            (self.net / name).mkdir()
        self._write("answers.json", ANSWERS)
        self._write("mutation.json", {"after": {"percent": 91.9}})
        (self.net / "tests" / "kept.names").write_text("a.A\na.B\na.C\na.D\n", encoding="utf-8")
        (self.net / "tests" / "compiled.names").write_text("a.A\na.B\na.C\n", encoding="utf-8")
        # The last class started and never ended.
        (self.net / "tests" / "run.tsv").write_text(
            "a.A\tstarted\na.A\tpassed\t5\na.B\tstarted\na.B\tfailed\t2\na.C\tstarted\n", encoding="utf-8"
        )
        self._write("osv-legacy/report.json", _scan(("old", "GHSA-1"), ("same", "GHSA-2")))
        self._write("osv-new/report.json", _scan(("same", "GHSA-2"), ("new", "GHSA-3")))
        self._write("latency-legacy.json", {"reads": 5, "p95_micros": [9000, 10000, 90000]})
        self._write("latency-new.json", {"reads": 5, "p95_micros": [12000, 12500, 13000]})
        self.task = self.net / "task.json"
        self._write("task.json", {"step": "s", "findings": [{"file": "A.java", "subject": "x"}]})

    def _write(self, name: str, document: Any) -> None:
        """Write a JSON file in the directory."""
        (self.net / name).write_text(json.dumps(document), encoding="utf-8")

    def _facts(self, task: Path | None = None) -> dict[str, int]:
        """Run the script and read what it prints."""
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            net_facts.main(self.net, task)
        lines = (line.split() for line in output.getvalue().splitlines())
        return {name: int(value) for name, value in lines}

    def test_every_check_gives_its_facts(self) -> None:
        """A class that did not compile is lost, and one without a result failed."""
        self.assertEqual(
            self._facts(),
            {
                "replay.compared": 8,
                "replay.different": 1,
                "net.tests": 4,
                "net.tests_lost": 1,
                "net.tests_failed": 2,
                "net.mutation_score": 91,
                "cves.before": 2,
                "cves.after": 2,
                "cves.added": 1,
                "latency.p95_increase": 25,
            },
        )

    def test_the_summary_has_the_names(self) -> None:
        """The report for the reviewer needs more than numbers."""
        self._facts()

        summary = json.loads((self.net / "net.json").read_text(encoding="utf-8"))
        self.assertEqual(summary["advisories"]["added"], {"GHSA-3": ["new:1"]})
        self.assertEqual(summary["advisories"]["fixed"], ["GHSA-1"])
        self.assertEqual(summary["tests"]["failed"], ["a.B", "a.C"])

    def test_the_agent_gets_what_it_can_repair(self) -> None:
        """The differences go behind what the analyzer wrote, without the content of the answers."""
        self._facts(self.task)

        findings = json.loads(self.task.read_text(encoding="utf-8"))["findings"]
        self.assertEqual(findings[0]["file"], "A.java")
        self.assertEqual(findings[1]["subject"], "another answer than before: GET /orders.json (status)")
        self.assertEqual(len(findings), 4)

    def test_a_check_without_results_gives_no_fact(self) -> None:
        """No number is not a good number."""
        for name in ("answers.json", "tests/run.tsv", "osv-new/report.json", "latency-new.json"):
            (self.net / name).unlink()

        self.assertEqual(self._facts(), {})

    def test_a_difference_under_the_noise_is_none(self) -> None:
        """Half a millisecond more is not a slower application."""
        self._write("latency-legacy.json", {"reads": 5, "p95_micros": [1000]})
        self._write("latency-new.json", {"reads": 5, "p95_micros": [1500]})

        self.assertEqual(self._facts()["latency.p95_increase"], 0)


if __name__ == "__main__":
    unittest.main()
