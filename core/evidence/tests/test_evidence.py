"""Tests of what the console shows behind an attempt.

Author: Ignacio Rodriguez Caro
"""

import json
import tempfile
import unittest
from pathlib import Path

import evidence


class EvidenceTest(unittest.TestCase):
    """Reads a step directory like the one of a run."""

    def setUp(self) -> None:
        """Make an empty step."""
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.step = Path(directory.name)

    def _write(self, name: str, content: object) -> None:
        """Write a file of the step, as JSON if it is not a text."""
        path = self.step / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content if isinstance(content, str) else json.dumps(content), encoding="utf-8")

    def test_an_attempt_that_left_nothing_has_empty_lists(self) -> None:
        """A build that failed has no net and no agent."""
        self.assertTrue(all(value == [] for value in evidence.collect(self.step, 1).values()))

    def test_has_both_sides_of_a_changed_answer(self) -> None:
        """A side that did not exist stays null. Long texts are cut."""
        differences = [{"where": "/name", "expected": "x" * 5000, "actual": None}]
        self._write(
            "net/2/answers.json", {"differences": [{"method": "GET", "path": "/a", "differences": differences}]}
        )

        (answer,) = evidence.collect(self.step, 2)["answers"]

        self.assertEqual(answer["request"], "GET /a")
        self.assertTrue(answer["differences"][0]["before"].endswith("(cut, 5000 characters)"))
        self.assertIsNone(answer["differences"][0]["after"])

    def test_only_has_the_agent_of_this_attempt(self) -> None:
        """Events keep their plain values, and there is a limit."""
        self._write("agent/2/events.jsonl", '{"time": 1, "event": "RULE", "odd": {"a": 1}}\n' * 500)

        self.assertEqual(evidence.collect(self.step, 1)["agent"], [])
        events = evidence.collect(self.step, 2)["agent"]
        self.assertEqual(events[0], {"time": 1, "event": "RULE"})
        self.assertEqual(len(events), evidence.MOST_ITEMS)

    def test_names_what_the_recipes_and_the_libraries_changed(self) -> None:
        """Files, recipes and advisories come with their names."""
        self._write("recipes.json", {"recipes": ["org.example.R"], "files": [{"path": "pom.xml"}]})
        self._write("net/1/net.json", {"advisories": {"added": {"GHSA-1": ["a:b:1", "c:d:2"]}, "fixed": ["GHSA-2"]}})

        found = evidence.collect(self.step, 1)

        self.assertEqual(found["files"], ["pom.xml"])
        self.assertEqual(found["advisoriesAdded"], ["GHSA-1 in a:b:1, c:d:2"])
        self.assertEqual(found["advisoriesFixed"], ["GHSA-2"])


if __name__ == "__main__":
    unittest.main()
