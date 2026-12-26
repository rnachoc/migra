"""Runs the hidden oracle cases of one variant against a running Brisa Pedidos. Python standard library only.

Usage: python runner.py --store DIR --base-url URL [--summary-only]
Exit code 0 when every case passes. With --summary-only only counts are printed (for the eval set).

Author: Ignacio Rodriguez Caro
"""

import argparse
import base64
import http.client
import json
import sys
import time
import urllib.error
import urllib.request
from decimal import Decimal
from pathlib import Path
from typing import Any

TIMEOUT_S = 30


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    """A redirect is an answer to check (traps 4 and 5), never something to follow."""

    def redirect_request(self, *args: Any, **kwargs: Any) -> None:
        """Refuses every redirect, so its status code reaches the check."""
        return None


_OPENER = urllib.request.build_opener(_NoRedirect)


def _same(expected: Any, actual: Any) -> bool:
    """Strict JSON equality: booleans never equal numbers, numbers compare as decimals.

    A string expected value matches only a decimal JSON number (money amounts are written as "12.50"
    in the cases, so no float rounding sneaks in). It never matches an integer or a string.
    """
    if isinstance(expected, bool) or isinstance(actual, bool):
        return expected is actual
    if isinstance(expected, (int, float, Decimal)) and isinstance(actual, (int, Decimal)):
        return Decimal(str(expected)) == Decimal(str(actual))
    if isinstance(expected, str) and isinstance(actual, Decimal):
        try:
            return Decimal(expected) == actual
        except ArithmeticError:
            return False
    if isinstance(expected, list) and isinstance(actual, list):
        return len(expected) == len(actual) and all(_same(e, a) for e, a in zip(expected, actual, strict=True))
    if isinstance(expected, dict) and isinstance(actual, dict):
        return expected.keys() == actual.keys() and all(_same(expected[k], actual[k]) for k in expected)
    return type(expected) is type(actual) and expected == actual


def check(expect: dict[str, Any], status: int, body: bytes) -> list[str]:
    """Returns the reasons the response does not match. Empty means it passes."""
    problems = []
    text = body.decode("utf-8", errors="replace")
    if status != expect["status"]:
        problems.append(f"status {status}, expected {expect['status']}")
    for needle in expect.get("contains", []):
        if needle not in text:
            problems.append(f"body does not contain {needle!r}")
    if "body_equals" in expect and text != expect["body_equals"]:
        problems.append(f"body {text!r}, expected {expect['body_equals']!r}")
    json_keys = ("json", "json_gte", "json_equals", "json_list_contains")
    if any(k in expect for k in json_keys):
        try:
            data = json.loads(text, parse_float=Decimal)
        except json.JSONDecodeError:
            return [*problems, "body is not JSON"]
        problems += _check_json(expect, data)
    return problems


def _check_json(expect: dict[str, Any], data: Any) -> list[str]:
    """Returns what does not match in a JSON answer."""
    problems = []
    if "json_equals" in expect and not _same(expect["json_equals"], data):
        problems.append(f"json {data!r}, expected {expect['json_equals']!r}")
    for item in expect.get("json_list_contains", []):
        if not isinstance(data, list) or not any(_same(item, got) for got in data):
            problems.append(f"json list does not contain {item!r}")
    for key, want in expect.get("json", {}).items():
        if not isinstance(data, dict) or key not in data or not _same(want, data[key]):
            got = data.get(key) if isinstance(data, dict) else data
            problems.append(f"json {key}={got!r}, expected {want!r}")
    for key, low in expect.get("json_gte", {}).items():
        got = data.get(key) if isinstance(data, dict) else None
        if not isinstance(got, (int, Decimal)) or isinstance(got, bool) or got < low:
            problems.append(f"json {key}={got!r}, expected at least {low}")
    return problems


def _request(base_url: str, case: dict[str, Any], users: dict[str, str]) -> tuple[int, bytes]:
    """Sends the request of a case. Returns status and body, with status 0 if there was no answer."""
    headers = {"Accept": "*/*"}
    data = None
    if "json_body" in case:
        data = json.dumps(case["json_body"]).encode("utf-8")
        headers["Content-Type"] = "application/json"
    elif "body_b64" in case:
        data = base64.b64decode(case["body_b64"])
        headers["Content-Type"] = case["content_type"]
    if case["user"]:
        token = base64.b64encode(f"{case['user']}:{users[case['user']]}".encode()).decode()
        headers["Authorization"] = f"Basic {token}"
    req = urllib.request.Request(base_url + case["path"], data=data, method=case["method"], headers=headers)
    try:
        with _OPENER.open(req, timeout=TIMEOUT_S) as resp:
            return resp.status, resp.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()
    except (urllib.error.URLError, http.client.HTTPException, OSError) as e:
        return 0, str(e).encode()


def wait_healthy(base_url: str, seconds: int) -> bool:
    """Waits until /health answers 200. Returns False when the time is over."""
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        try:
            with urllib.request.urlopen(base_url + "/health", timeout=5) as resp:
                if resp.status == 200:
                    return True
        except (urllib.error.URLError, http.client.HTTPException, OSError):
            pass
        time.sleep(1)
    return False


def main(argv: list[str] | None = None) -> int:
    """Runs every case and prints the result. Returns the exit status: 0 passed, 1 failed, 2 could not run."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--store", type=Path, required=True)
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--summary-only", action="store_true")
    parser.add_argument("--wait", type=int, default=180, help="seconds to wait for /health")
    args = parser.parse_args(argv)
    manifest = json.loads((args.store / "manifest.json").read_text(encoding="utf-8"))
    cases = json.loads((args.store / "cases.json").read_text(encoding="utf-8"))
    unknown_users = {c["user"] for c in cases if c["user"]} - set(manifest["users"])
    if not cases or unknown_users:
        print(f"oracles: bad store (cases: {len(cases)}, unknown users: {sorted(unknown_users)})")
        return 2
    if not wait_healthy(args.base_url, args.wait):
        print("oracles: the app never became healthy")
        return 2
    failed = 0
    for case in cases:
        status, body = _request(args.base_url, case, manifest["users"])
        problems = check(case["expect"], status, body)
        failed += bool(problems)
        if not args.summary_only:
            verdict = "PASS" if not problems else "FAIL " + "; ".join(problems)
            print(f"{case['id']} (trap {case['trap']}): {verdict}")
    print(f"oracles {manifest['variant']}: {len(cases) - failed}/{len(cases)} passed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
