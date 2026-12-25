"""The oracle runner's response checks (targets/oracles/runner.py)."""

import importlib.util
import json
import unittest

from .support import REPO_ROOT

_spec = importlib.util.spec_from_file_location("runner", REPO_ROOT / "targets" / "oracles" / "runner.py")
assert _spec and _spec.loader
runner = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(runner)


def body(data: object) -> bytes:
    return json.dumps(data).encode()


class RunnerCheckTest(unittest.TestCase):
    def test_status_mismatch(self) -> None:
        self.assertEqual(runner.check({"status": 200}, 404, b""), ["status 404, expected 200"])

    def test_contains_and_body_equals(self) -> None:
        self.assertEqual(runner.check({"status": 200, "contains": ["ñ"]}, 200, "Íñigo".encode()), [])
        self.assertTrue(runner.check({"status": 200, "body_equals": "a"}, 200, b"a\n"))

    def test_json_numbers_compare_as_decimals(self) -> None:
        expect = {"status": 200, "json": {"total": "12.50"}}
        self.assertEqual(runner.check(expect, 200, b'{"total": 12.5}'), [])
        self.assertTrue(runner.check(expect, 200, b'{"total": 12.51}'))

    def test_booleans_are_not_numbers(self) -> None:
        self.assertTrue(runner.check({"status": 200, "json": {"active": False}}, 200, body({"active": 0})))
        self.assertEqual(runner.check({"status": 200, "json": {"active": False}}, 200, body({"active": False})), [])

    def test_json_gte_and_list_contains(self) -> None:
        self.assertEqual(runner.check({"status": 200, "json_gte": {"id": 1001}}, 200, body({"id": 1001})), [])
        self.assertTrue(runner.check({"status": 200, "json_gte": {"id": 1001}}, 200, body({"id": 4})))
        self.assertEqual(runner.check({"status": 200, "json_list_contains": ["a"]}, 200, body(["a", "b"])), [])
        self.assertTrue(runner.check({"status": 200, "json_list_contains": ["c"]}, 200, body({"c": 1})))

    def test_non_json_body(self) -> None:
        self.assertEqual(runner.check({"status": 200, "json": {"a": 1}}, 200, b"<html>"), ["body is not JSON"])


if __name__ == "__main__":
    unittest.main()
