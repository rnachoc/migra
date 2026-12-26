"""Asks Grafana for the dashboard and for every panel in it, and tries to read and write what the account may not.

    python check.py <address of Grafana>

It expects the run of test-run.sql. Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import sys
import urllib.error
import urllib.request
from typing import Any

RUN = "'00000000-0000-0000-0000-000000000001'"
# The values of each panel, column by column.
EXPECTED = {
    "Steps passed": [[1]],
    "Attempts": [[3]],
    "Work time": [[240]],
    "Tokens": [[1500]],
    "Model cost": [[0.25]],
    "Cheats blocked": [[2]],
    "Steps": [["first", "second", "third"], ["READY", "ESCALATED", "BLOCKED"], [2, 1, 0], [7, None, None]],
    "Rules that did not hold": [["builds"], [2]],
    "Time per step": [["first", "second"], [180, 60]],
    "Tokens per step": [["first", "second"], [1000, 500]],
}
FORBIDDEN = [
    "SELECT started_by FROM public.run",
    "SELECT payload FROM public.audit_log",
    "BEGIN READ WRITE; CREATE TABLE report.mine (id int)",
    "BEGIN READ WRITE; CREATE TABLE public.mine (id int)",
    "BEGIN READ WRITE; DELETE FROM report.run",
]


def ask(address: str, path: str, body: dict[str, Any] | None = None) -> dict[str, Any]:
    """Send a request without an account. An error of the database comes back as a document too."""
    data = None if body is None else json.dumps(body).encode()
    request = urllib.request.Request(address + path, data, {"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        return json.loads(error.read() or b"{}") | {"status": error.code}


def query(address: str, sql: str) -> tuple[list[list[Any]], str]:
    """Run SQL as a panel does. Returns the columns and the error."""
    question = {"refId": "A", "datasource": {"uid": "migra"}, "rawSql": sql, "format": "table"}
    answer = ask(address, "/api/ds/query", {"queries": [question], "from": "now-1h", "to": "now"})
    result = answer.get("results", {}).get("A", {})
    frames = result.get("frames") or [{}]
    return frames[0].get("data", {}).get("values", []), result.get("error", "")


def main(address: str) -> int:
    """Check everything and count the faults."""
    faults = 0

    def check(what: str, good: bool, found: object = "") -> None:
        """Print one result."""
        nonlocal faults
        faults += not good
        print(f"{'ok  ' if good else 'FAIL'} {what}" + ("" if good else f": {found}"))

    dashboard = ask(address, "/api/dashboards/uid/migra").get("dashboard", {})
    panels = {panel["title"]: panel["targets"][0]["rawSql"] for panel in dashboard.get("panels", [])}
    check("the dashboard has the expected panels", panels.keys() == EXPECTED.keys(), sorted(panels))
    for title, sql in panels.items():
        values, error = query(address, sql.replace("${run:sqlstring}", RUN))
        check(f"panel: {title}", not error and values == EXPECTED.get(title), error or values)
    runs, error = query(address, dashboard["templating"]["list"][0]["query"])
    check("the list of runs", runs == [["test-app, 2026-01-01 10:00"], [RUN.strip("'")]], error or runs)
    for sql in FORBIDDEN:
        values, error = query(address, sql)
        check(f"refused: {sql}", "permission denied" in error, error or values)
    saved = ask(address, "/api/dashboards/db", {"dashboard": {"title": "mine"}, "overwrite": True})
    check("a visitor cannot save a dashboard", saved.get("status") in (401, 403), saved)
    return min(faults, 1)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
