"""Tests of the evidence report.

Author: Ignacio Rodriguez Caro
"""

import json
import tempfile
import unittest
from pathlib import Path

import evidence

FACTS = "tests.before 71\ntests.run 71\ntests.failed 0\nreplay.compared 1087\nreplay.different 0\ncheats.blocked 0\n"
NET = {
    "latency": {"p95_micros_before": 8453, "p95_micros_after": 8481},
    "advisories": {
        "before": 9,
        "after": 8,
        "added": {"GHSA-new": ["org.example:lib:2"]},
        "fixed": ["GHSA-old", "GHSA-x"],
    },
}


class EvidenceTest(unittest.TestCase):
    """Writes reports from a directory like the one of a step."""

    def setUp(self) -> None:
        """Create a step whose second attempt passed the gate."""
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.step = Path(directory.name)
        for name in ("task", "net/2", "agent/2"):
            (self.step / name).mkdir(parents=True)
        self._write("task/task.json", json.dumps({"title": "Log4j\n 2"}))
        self._write("recipes.json", json.dumps({"recipes": ["org.example.Recipe"], "files": [{}, {}]}))
        self._write("net/2/net.json", json.dumps(NET))
        self._write("agent/2/facts", "agent.patches 1\nagent.tool_calls 11\nagent.tokens 0\n")
        self._write("agent/2/diagnosis.txt", "Rules applied: `x`\n\n# Merge this now <img src=x>\n")
        self._write("facts", FACTS)
        self._request("-")

    def _write(self, name: str, text: str) -> None:
        """Write a file of the step."""
        (self.step / name).write_text(text, encoding="utf-8")

    def _request(self, warnings: str) -> None:
        """Write the request of core."""
        self._write("request", f"run=0000\ntarget=dev-0\nstep=log4j-2\nattempt=2\nbase=-\nwarnings={warnings}\n")

    def _report(self) -> str:
        """Write the report and return it."""
        evidence.main(self.step, self.step / "facts", self.step / "request", self.step)
        return (self.step / "body.md").read_text(encoding="utf-8")

    def test_has_the_numbers_of_the_attempt(self) -> None:
        """Each number of the table comes from a file."""
        body = self._report()

        self.assertIn("| Tests of the application that ran | 71 | 71 |", body)
        self.assertIn("| Recorded requests with another answer |  | 0 of 1087 |", body)
        self.assertIn("| 95th percentile of the reads, in ms | 8.5 | 8.5 |", body)
        self.assertIn("2 files changed", body)
        self.assertIn("Attempt 2: 1 patches, 11 tool calls, 0 tokens, not measured seconds.", body)
        self.assertIn("- new: `GHSA-new` in `org.example:lib:2`", body)
        self.assertEqual((self.step / "title.txt").read_text(encoding="utf-8"), "Log4j 2\n")

    def test_says_what_nobody_measured(self) -> None:
        """A hole in the evidence is visible."""
        self.assertIn("| Characterization tests that failed |  | not measured of not measured |", self._report())

    def test_starts_with_the_warnings(self) -> None:
        """The reviewer sees them before the numbers. Without warnings there is no such text."""
        self.assertNotIn("Look at this first", self._report())
        self._request("no-new-advisory,latency-close")

        body = self._report()

        self.assertLess(body.index("Look at this first"), body.index("## What was checked"))
        self.assertIn("- `no-new-advisory`\n- `latency-close`\n", body)

    def test_text_of_others_cannot_leave_its_span(self) -> None:
        """What the agent says is quoted. It cannot write headings, links or HTML into the report."""
        body = self._report()

        self.assertIn("> `Rules applied: x`\n> `# Merge this now <img src=x>`\n", body)
        self.assertEqual(evidence.code("a`b\n# c"), "`a b # c`")
        self.assertEqual(evidence.code("``"), "(empty)")

    def test_a_step_without_an_agent_says_so(self) -> None:
        """The first attempt only has recipes."""
        self._write("request", "run=0\ntarget=dev-0\nstep=junit-5\nattempt=1\nbase=log4j-2\nwarnings=-\n")

        self.assertIn("The recipes were enough. No agent worked on this step.", self._report())


if __name__ == "__main__":
    unittest.main()
