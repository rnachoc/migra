"""Turns what `check-net.sh` measured into facts for the gate: python net_facts.py <net-dir> [task.json]

It prints one "name number" per line and writes net.json, which has the names behind the numbers for the evidence report
and adds the differences to the task of the agent. A check without results gives no fact, never a good one. Standard
library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import statistics
import sys
from pathlib import Path
from typing import Any

# A difference under one millisecond is noise of the measure, not something that a client notices.
NOISE_MICROS = 1000
# The agent pays for every line that it reads. The first differences usually have the same cause as the others.
MAX_FINDINGS = 20


def _load(path: Path) -> Any | None:
    """Read a JSON file, or return None when the check did not leave it."""
    return json.loads(path.read_text(encoding="utf-8")) if path.is_file() else None


def _names(path: Path) -> list[str]:
    """Read a list with one name in each line."""
    return [line for line in path.read_text(encoding="utf-8").splitlines() if line]


def answers(net: Path) -> tuple[dict[str, int], dict[str, Any]]:
    """Return how many requests were compared and which ones got another answer."""
    report = _load(net / "answers.json")
    if report is None:
        return {}, {}
    changed = [
        {
            "id": it["id"],
            "request": f"{it['method']} {it['path']}",
            "where": sorted({d["where"] for d in it["differences"]}),
        }
        for it in report["differences"]
    ]
    facts = {"replay.compared": report["compared"], "replay.different": report["different"]}
    return facts, {"answers": {"requests": report["requests"], "compared": report["compared"], "different": changed}}


def tests(net: Path) -> tuple[dict[str, int], dict[str, Any]]:
    """Return the characterization tests that fail, and the ones that can no longer say anything."""
    results = net / "tests" / "run.tsv"
    mutation = _load(net / "mutation.json")
    if mutation is None or not results.is_file():
        return {}, {}
    kept = _names(net / "tests" / "kept.names")
    compiled = _names(net / "tests" / "compiled.names")
    # A class has a line when it starts and another one with its result. Only the result can say that it passed.
    lines = [line.split("\t") for line in _names(results)]
    passed = {fields[0] for fields in lines if fields[1:2] == ["passed"]}
    lost = sorted(set(kept) - set(compiled))
    failed = sorted(set(compiled) - passed)
    score = int(mutation["after"]["percent"])
    facts = {
        "net.tests": len(kept),
        "net.tests_lost": len(lost),
        "net.tests_failed": len(failed),
        "net.mutation_score": score,
    }
    return facts, {"tests": {"kept": len(kept), "lost": lost, "failed": failed, "mutation_score": score}}


def _advisories(report: dict[str, Any]) -> dict[str, set[str]]:
    """Return each advisory with the libraries that have it. Two databases can name the same one, so a group is one."""
    found: dict[str, set[str]] = {}
    for result in report.get("results") or []:
        for package in result["packages"]:
            library = f"{package['package']['name']}:{package['package']['version']}"
            for group in package.get("groups") or []:
                found.setdefault(min(group["ids"]), set()).add(library)
    return found


def libraries(net: Path) -> tuple[dict[str, int], dict[str, Any]]:
    """Return the known vulnerabilities before and after."""
    old, new = (_load(net / directory / "report.json") for directory in ("osv-legacy", "osv-new"))
    if old is None or new is None:
        return {}, {}
    before, after = _advisories(old), _advisories(new)
    added = {name: sorted(after[name]) for name in sorted(after.keys() - before.keys())}
    fixed = sorted(before.keys() - after.keys())
    facts = {"cves.before": len(before), "cves.after": len(after), "cves.added": len(added)}
    return facts, {"advisories": {"before": len(before), "after": len(after), "added": added, "fixed": fixed}}


def latency(net: Path) -> tuple[dict[str, int], dict[str, Any]]:
    """Return how much slower the reads are, in percent. Faster is 0."""
    old, new = (_load(net / f"latency-{version}.json") for version in ("legacy", "new"))
    if old is None or new is None:
        return {}, {}
    before, after = (int(statistics.median(it["p95_micros"])) for it in (old, new))
    increase = 0 if after - before < NOISE_MICROS else (after - before) * 100 // max(before, 1)
    summary = {
        "reads": new["reads"],
        "p95_micros_before": before,
        "p95_micros_after": after,
        "increase_percent": increase,
    }
    return {"latency.p95_increase": increase}, {"latency": summary}


def findings(summary: dict[str, Any]) -> list[dict[str, str]]:
    """Return what the agent can repair: the answers that changed and the tests that fail, without their content."""
    changed = [
        {"file": "", "subject": f"another answer than before: {it['request']} ({', '.join(it['where'])})"}
        for it in summary.get("answers", {}).get("different", [])
    ]
    failed = [
        {"file": "", "subject": f"another behavior than before: {name}"}
        for name in summary.get("tests", {}).get("failed", [])
    ]
    return (changed + failed)[:MAX_FINDINGS]


def main(net: Path, task: Path | None) -> None:
    """Print the facts of every check that has results, write the summary and complete the task of the agent."""
    facts: dict[str, int] = {}
    summary: dict[str, Any] = {}
    for check in (answers, tests, libraries, latency):
        new_facts, new_summary = check(net)
        facts |= new_facts
        summary |= new_summary
    (net / "net.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    if task is not None and task.is_file():
        document = _load(task)
        document["findings"] += findings(summary)
        task.write_text(json.dumps(document, indent=2) + "\n", encoding="utf-8")
    for name, value in facts.items():
        print(name, value)


if __name__ == "__main__":
    if len(sys.argv) not in (2, 3):
        sys.exit("usage: net_facts.py <net-dir> [task.json]")
    main(Path(sys.argv[1]), Path(sys.argv[2]) if len(sys.argv) == 3 else None)
