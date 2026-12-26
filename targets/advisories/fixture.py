"""A frozen part of the OSV database, so that the golden tests of the analyzer give the same result every day.

The advisories come from the GitHub Advisory Database (CC-BY 4.0) through https://osv.dev. See README.md.

Author: Ignacio Rodriguez Caro

Usage:
    python fixture.py trim <all.zip> <inventory.json...> > advisories.jsonl
    python fixture.py pack <advisories.jsonl> <all.zip>
"""

import json
import sys
import zipfile
from collections.abc import Iterable, Iterator
from pathlib import Path
from typing import Any

KEPT_FIELDS = ("id", "modified", "aliases", "severity")
# The oldest date a zip file can hold. A fixed one keeps the bytes the same on every machine.
FIXED_DATE = (1980, 1, 1, 0, 0, 0)


def library_names(inventories: Iterable[Path]) -> set[str]:
    """Returns the group:artifact names of all libraries in some inventories."""
    names: set[str] = set()
    for inventory in inventories:
        for library in json.loads(inventory.read_text(encoding="utf-8"))["libraries"]:
            names.add(":".join(library["artifact"].split(":")[:2]))
    return names


def trim(advisory: dict[str, Any], names: set[str]) -> dict[str, Any] | None:
    """Keeps what the scanner needs of an advisory. Returns None when it is about other libraries or withdrawn."""
    affected = [
        {key: entry[key] for key in ("package", "ranges", "versions") if key in entry}
        for entry in advisory.get("affected", [])
        if entry["package"]["name"] in names
    ]
    if not affected or "withdrawn" in advisory:
        return None
    for entry in affected:
        entry["package"] = {key: entry["package"][key] for key in ("ecosystem", "name")}
        # The ranges say the same as the list of versions, which can be very long.
        if entry.get("ranges"):
            entry.pop("versions", None)
    trimmed = {key: advisory[key] for key in KEPT_FIELDS if key in advisory}
    severity = advisory.get("database_specific", {}).get("severity")
    return {**trimmed, "affected": affected, "database_specific": {"severity": severity}}


def trimmed_advisories(database: Path, names: set[str]) -> Iterator[dict[str, Any]]:
    """Returns the advisories of a database about some libraries, ordered by id."""
    with zipfile.ZipFile(database) as archive:
        for name in sorted(archive.namelist()):
            advisory = trim(json.loads(archive.read(name)), names)
            if advisory is not None:
                yield advisory


def pack(lines: Path, database: Path) -> None:
    """Writes a database file from the text form. The same text always gives the same bytes."""
    database.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(database, "w", zipfile.ZIP_STORED) as archive:
        for line in lines.read_text(encoding="utf-8").splitlines():
            entry = zipfile.ZipInfo(json.loads(line)["id"] + ".json", FIXED_DATE)
            archive.writestr(entry, line)


def main(arguments: list[str]) -> int:
    """Runs one command and returns the exit status."""
    match arguments:
        case ["trim", database, first, *others]:
            names = library_names(Path(path) for path in (first, *others))
            for advisory in trimmed_advisories(Path(database), names):
                print(json.dumps(advisory, sort_keys=True, separators=(",", ":")))
        case ["pack", lines, database]:
            pack(Path(lines), Path(database))
        case _:
            print(__doc__, file=sys.stderr)
            return 64
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
