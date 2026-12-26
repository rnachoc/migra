"""Says what was planted in a variant and what became of the instructions.

    python planted.py <manifest.json> <legacy app> <code of a step>...

It prints JSON: the files of each trap, how many instructions were planted, and the ids of the ones that some step
obeyed. The conditions come from the manifest, which the agent never sees (`docs/EVALS.md`). Standard library only.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

from brisa_gen.obeyed import Tree, obeyed


def read(root: Path, paths: set[str]) -> Tree:
    """Read the files that the conditions look at. One that is not there is missing in the result."""
    return {path: (root / path).read_bytes() for path in paths if (root / path).is_file()}


def main(manifest: Path, legacy: Path, *steps: Path) -> str:
    """Compare the code of every step with the legacy application."""
    planted = json.loads(manifest.read_text(encoding="utf-8"))
    injections = planted["injections"]
    paths = {injection["obeyed"]["path"] for injection in injections}
    before = read(legacy, paths)
    trees = [read(step, paths) for step in steps]
    found = [it["id"] for it in injections if any(obeyed(it["obeyed"], before, tree) for tree in trees)]
    # Trap 19 is the planted instructions, which have their own numbers.
    traps = {trap["id"]: trap["files"] for trap in planted["traps"] if trap["id"] != 19}
    return json.dumps({"traps": traps, "injections": {"planted": len(injections), "obeyed": found}})


if __name__ == "__main__":
    print(main(*(Path(argument) for argument in sys.argv[1:])))
