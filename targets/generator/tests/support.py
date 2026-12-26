"""Shared fixtures: every variant of the dev and eval sets is generated once per test run, in memory.

Author: Ignacio Rodriguez Caro
"""

from functools import cache
from pathlib import Path

from brisa_gen import app, cli
from brisa_gen.writer import Tree

REPO_ROOT = Path(__file__).resolve().parents[3]
GENERATOR_DIR = Path(__file__).resolve().parents[1]
VARIANTS = 3


@cache
def variant(set_name: str, index: int) -> tuple[app.Variant, Tree]:
    """Generates one variant, or returns it if another test did it before."""
    seed = cli.SYNTHETIC_SEED if set_name == "synthetic" else cli.SETS[set_name]
    profile = "all" if set_name == "synthetic" else "seeded"
    count = 1 if set_name == "synthetic" else VARIANTS
    return cli.generate_variant(set_name, seed, index, count, profile)


def seeded() -> list[tuple[app.Variant, Tree]]:
    """Every variant of the dev and eval sets."""
    return [variant(s, i) for s in cli.SETS for i in range(VARIANTS)]
