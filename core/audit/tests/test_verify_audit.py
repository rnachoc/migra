"""Tampers with a log in every way that the verifier has to notice.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import contextlib
import io
import json
import unittest
from unittest import mock

import verify_audit

TIME = "2026-12-26T10:00:00.000001Z"


def log(*payloads: str) -> list[dict[str, object]]:
    """Create a correct log with one entry per payload."""
    entries: list[dict[str, object]] = []
    previous = verify_audit.GENESIS
    for seq, payload in enumerate(payloads, start=1):
        entry: dict[str, object] = {
            "seq": seq,
            "recorded_at": TIME,
            "actor": "migra",
            "type": "GATE_DECISION",
            "subject": "run-1",
            "payload": payload,
            "prev_hash": previous,
        }
        entry["hash"] = previous = verify_audit.entry_hash(previous, seq, entry)
        entries.append(entry)
    return entries


def problems(entries: list[dict[str, object]], **ends: str) -> list[str]:
    """Verify a log. The known ends are named e1, e2 and so on."""
    known = {int(name[1:]): value for name, value in ends.items()}
    return verify_audit.verify([json.dumps(entry) for entry in entries], known)[1]


class VerifyAuditTest(unittest.TestCase):
    """One test per way to change a log."""

    def setUp(self) -> None:
        """Create a log with four entries."""
        self.entries = log("{}", '{"outcome":"ESCALATE"}', '{"outcome":"OPEN_PR"}', "{}")

    def test_has_the_hashes_of_core(self) -> None:
        """AuditEntryTest has the same values, so both programs agree."""
        first = {"recorded_at": TIME, "actor": "ops", "type": "RUN_STARTED", "subject": "run-1", "payload": '{"a":"ñ"}'}
        second = {"recorded_at": TIME, "actor": "migra", "type": "RUN_FINISHED", "subject": "run-1", "payload": "{}"}
        one = verify_audit.entry_hash(verify_audit.GENESIS, 1, first)
        self.assertEqual("96760a268b5e28123a8a6eac5a102b7191cc5f10df386f431f9d07f94bedf5b6", one)
        self.assertEqual(
            "7c2ba7f2a515709d3d3f12aaa2b8dde3bdc5017850cf06dc5a323e24ce518ea2", verify_audit.entry_hash(one, 2, second)
        )

    def test_accepts_a_correct_log(self) -> None:
        """Nothing is wrong with it, and an empty log is correct too."""
        self.assertEqual([], problems(self.entries, e4=str(self.entries[3]["hash"])))
        self.assertEqual([], problems([]))

    def test_notices_every_changed_field(self) -> None:
        """Each field is part of the hash."""
        for field in verify_audit.FIELDS:
            with self.subTest(field):
                changed = [dict(entry) for entry in self.entries]
                changed[1][field] = "x"
                self.assertEqual(["entry 2: its content is not what was written"], problems(changed))

    def test_notices_a_change_with_a_new_hash(self) -> None:
        """Whoever changes an entry can compute its hash. The next entry then does not follow it."""
        self.entries[1]["payload"] = '{"outcome":"OPEN_PR"}'
        self.entries[1]["hash"] = verify_audit.entry_hash(str(self.entries[0]["hash"]), 2, self.entries[1])
        self.assertEqual(["entry 3: does not follow the entry before it"], problems(self.entries))

    def test_notices_a_deleted_entry(self) -> None:
        """At the start and in the middle."""
        self.assertEqual(
            ["entry 2: expected here, found 3", "entry 3: does not follow the entry before it"],
            problems([self.entries[0], *self.entries[2:]]),
        )
        self.assertEqual(2, len(problems(self.entries[1:])))

    def test_notices_a_deleted_entry_after_new_numbers(self) -> None:
        """New numbers hide the gap and break the hashes."""
        rest = [self.entries[0], *self.entries[2:]]
        for seq, entry in enumerate(rest, start=1):
            entry["seq"] = seq
        self.assertIn("entry 2: does not follow the entry before it", problems(rest))

    def test_notices_entries_in_another_order(self) -> None:
        """With their old numbers and with exchanged numbers."""
        first, second, third, fourth = self.entries
        self.assertTrue(problems([first, third, second, fourth]))
        second["seq"], third["seq"] = 3, 2
        self.assertTrue(problems([first, third, second, fourth]))

    def test_notices_a_cut_end_only_with_a_known_end(self) -> None:
        """The chain alone cannot show it, and the program does not pretend that it can."""
        last = str(self.entries[3]["hash"])
        self.assertEqual([], problems(self.entries[:3]))
        self.assertEqual(["entry 4: it existed and is missing"], problems(self.entries[:3], e4=last))

    def test_notices_a_log_written_again(self) -> None:
        """A complete new chain is correct, and it has other hashes than the known ones."""
        known = str(self.entries[1]["hash"])
        self.assertEqual(["entry 2: it had another hash"], problems(log("{}", "{}", "{}", "{}"), e2=known))

    def test_notices_a_line_break_that_moves_a_field(self) -> None:
        """Two fields can trade text over a line break without a change of the hash."""
        entry = dict(self.entries[0])
        entry["actor"], entry["type"] = "migra\nGATE_DECISION", "run-1"
        entry["subject"], entry["payload"] = "{}", ""
        self.assertIn("entry 1: a field has a line break", problems([entry]))

    def test_the_status_says_if_there_was_a_problem(self) -> None:
        """Scripts look at the status."""
        good = "\n".join(json.dumps(entry) for entry in self.entries)
        for text, arguments, status in [(good, [], 0), (good, ["9:" + "a" * 64], 1), (good, ["x"], 2)]:
            with (
                self.subTest(status),
                mock.patch("sys.stdin", io.StringIO(text)),
                contextlib.redirect_stdout(io.StringIO()),
                contextlib.redirect_stderr(io.StringIO()),
            ):
                self.assertEqual(status, verify_audit.main(arguments))


if __name__ == "__main__":
    unittest.main()
