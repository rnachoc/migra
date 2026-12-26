"""Checks the audit log of Migra without using any code of Migra (ADR 0015).

    core/verify-audit.sh [seq:hash ...]          reads the database and calls this program
    python verify_audit.py [seq:hash ...] < log  one JSON object per line, in the order of seq

The hash of an entry covers the hash of the entry before and every field of its own. So a changed, deleted, inserted or
moved entry breaks the chain at that place. Entries cut from the end leave a correct chain that is shorter. To notice
that, pass the ends that you know from somewhere else, such as the events in Kafka or a report: `seq:hash`.

It prints every problem and ends with status 1 if there is one. Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import hashlib
import json
import re
import sys
from collections.abc import Iterable

FIELDS = ("recorded_at", "actor", "type", "subject", "payload")
GENESIS = "0" * 64
_END = re.compile(r"(\d{1,18}):([0-9a-f]{64})")


def entry_hash(previous: str, seq: int, entry: dict[str, object]) -> str:
    """Compute the hash that an entry must have after another one."""
    text = "\n".join([previous, str(seq), *(str(entry[field]) for field in FIELDS)])
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def verify(lines: Iterable[str], known_ends: dict[int, str]) -> tuple[int, list[str]]:
    """Return how many entries there are and what is wrong with them."""
    problems = []
    expected_seq, previous, count = 1, GENESIS, 0
    hashes = {}
    for line in lines:
        if not line.strip():
            continue
        entry = json.loads(line)
        seq, stored = int(entry["seq"]), str(entry["hash"])
        count += 1
        if seq != expected_seq:
            problems.append(f"entry {expected_seq}: expected here, found {seq}")
        if entry["prev_hash"] != previous:
            problems.append(f"entry {seq}: does not follow the entry before it")
        if any("\n" in str(entry[field]) for field in FIELDS):
            problems.append(f"entry {seq}: a field has a line break")
        if entry_hash(str(entry["prev_hash"]), seq, entry) != stored:
            problems.append(f"entry {seq}: its content is not what was written")
        hashes[seq] = stored
        expected_seq, previous = seq + 1, stored
    for seq, expected in sorted(known_ends.items()):
        if seq not in hashes:
            problems.append(f"entry {seq}: it existed and is missing")
        elif hashes[seq] != expected:
            problems.append(f"entry {seq}: it had another hash")
    return count, problems


def main(arguments: list[str]) -> int:
    """Check the log on the standard input. Return 0 if it is complete, 1 if not and 2 for wrong arguments."""
    ends = [_END.fullmatch(argument) for argument in arguments]
    if not all(ends):
        print("usage: verify_audit.py [seq:hash ...] < log", file=sys.stderr)
        return 2
    count, problems = verify(sys.stdin, {int(end[1]): end[2] for end in ends if end})
    for problem in problems:
        print(problem)
    print(f"audit log: {count} entries, {len(problems)} problems")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
