"""Prints allowlist entries for every artifact in the Maven repositories of trusted builds.

Usage: python collect_allowlist.py <repository>...   (see `make maven-allowlist`)

Only repositories filled by builds of code that is in this repository, that it generated, or that comes
from an open source target at its pinned commit may be given here. A repository that an agent build
could write to would let the agent extend its own list.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import sys
from collections.abc import Iterable
from pathlib import Path

from gate import parse_repository_path


def collect(repositories: Iterable[Path]) -> list[str]:
    """Return the sorted coordinates of every released artifact found."""
    found = set()
    for repository in repositories:
        for file in repository.rglob("*"):
            coordinates = parse_repository_path(file.relative_to(repository).as_posix())
            # Snapshots are what the build installed itself. They never come from Maven Central.
            if coordinates is not None and not coordinates.version.endswith("-SNAPSHOT"):
                found.add(str(coordinates))
    return sorted(found)


def main() -> None:
    """Print the entries for the repositories given as arguments, one per line."""
    repositories = [Path(argument) for argument in sys.argv[1:]]
    if not repositories or not all(path.is_dir() for path in repositories):
        sys.exit("usage: collect_allowlist.py <repository>...")
    sys.stdout.write("".join(f"{line}\n" for line in collect(repositories)))


if __name__ == "__main__":
    main()
