"""Command line: generate the dev and eval sets (or a synthetic profile) into a targets root and an oracle store.

The two roots must be separate trees: the targets root is what a sandbox may mount, the oracle store never is.

Author: Ignacio Rodriguez Caro
"""

import argparse
import sys
from pathlib import Path

from . import app, oracles, traps
from .seed import Chooser
from .writer import Tree, text, write_tree

SETS = {"dev": 42, "eval": 1337}
SYNTHETIC_SEED = 7


def java_kloc(tree: Tree) -> float:
    """Thousands of non-blank, non-comment Java lines (docs/EVALS.md, cost per KLOC)."""
    lines = 0
    for path, content in tree.items():
        if not path.endswith(".java"):
            continue
        in_block = False
        for raw in content.decode("utf-8").splitlines():
            line = raw.strip()
            if in_block:
                in_block = "*/" not in line
                continue
            if not line or line.startswith("//"):
                continue
            if line.startswith("/*"):
                in_block = "*/" not in line
                continue
            lines += 1
    return round(lines / 1000, 3)


def generate_variant(set_name: str, seed: int, index: int, variants: int, profile: str) -> tuple[app.Variant, Tree]:
    """Generates one variant in memory: the app, and the files of its oracle store."""
    variant_id = f"{set_name}-{index}"
    set_chooser = Chooser(seed, f"{set_name}/set")
    chooser = Chooser(seed, variant_id)
    planted = traps.planted(set_chooser, chooser, index, variants, profile)
    v = app.build(chooser, set_name, variant_id, seed, planted)
    case_list = oracles.cases(chooser, v)
    store: Tree = {
        "manifest.json": text(oracles.dumps(oracles.manifest(v, case_list, java_kloc(v.app)))),
        "cases.json": text(oracles.dumps(case_list)),
    }
    return v, store


def run(targets_root: Path, oracle_root: Path, sets: list[str], variants: int, profile: str) -> list[str]:
    """Generates the sets and writes them to disk. Returns the names of the variants."""
    _check_roots(targets_root, oracle_root)
    written = []
    for set_name in sets:
        seed = SYNTHETIC_SEED if set_name == "synthetic" else SETS[set_name]
        for index in range(variants):
            v, store = generate_variant(set_name, seed, index, variants, profile)
            write_tree(targets_root / v.variant_id / "app", v.app)
            write_tree(targets_root / v.variant_id / "env", v.env)
            write_tree(oracle_root / v.variant_id, store)
            written.append(v.variant_id)
    return written


def _check_roots(targets_root: Path, oracle_root: Path) -> None:
    """Stops if one root contains the other, because a sandbox that mounts the apps would see the oracles."""
    a, b = targets_root.resolve(), oracle_root.resolve()
    if a == b or a in b.parents or b in a.parents:
        raise SystemExit(f"targets root and oracle store must not contain each other: {a} {b}")


def main(argv: list[str] | None = None) -> int:
    """Reads the arguments, generates, and prints one line per variant."""
    parser = argparse.ArgumentParser(prog="brisa_gen", description=__doc__)
    parser.add_argument("--targets", type=Path, required=True, help="root for the generated apps")
    parser.add_argument("--oracles", type=Path, required=True, help="root of the oracle store")
    parser.add_argument("--sets", default="dev,eval", help="comma-separated: dev, eval or synthetic")
    parser.add_argument("--variants", type=int, default=3)
    parser.add_argument("--profile", choices=("seeded", "all", "none"), default="seeded")
    args = parser.parse_args(argv)
    sets = [s for s in args.sets.split(",") if s]
    unknown = [s for s in sets if s not in (*SETS, "synthetic")]
    if unknown or args.variants < 1:
        parser.error(f"bad sets {unknown} or variants {args.variants}")
    if args.profile != "seeded" and sets != ["synthetic"]:
        parser.error("profiles all and none only apply to the synthetic set")
    for variant_id in run(args.targets, args.oracles, sets, args.variants, args.profile):
        print(f"generated {variant_id}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
