"""Which traps each variant plants. The catalogue (targets/catalogue/traps.json) is the source of truth.

Author: Ignacio Rodriguez Caro
"""

import json
from dataclasses import dataclass, field
from pathlib import Path

from .seed import Chooser

CATALOGUE = Path(__file__).resolve().parents[2] / "catalogue" / "traps.json"

PLANT_PERCENT = 50


@dataclass(frozen=True)
class Trap:
    """One entry of the catalogue. `probes` names the tests that reproduce it."""

    id: int
    title: str
    status: str
    plantable: bool
    source: str = ""
    probes: dict[str, str] = field(default_factory=dict)
    removed_reason: str = ""


def catalogue(path: Path = CATALOGUE) -> list[Trap]:
    """Reads every trap of the catalogue, also the removed ones."""
    data = json.loads(path.read_text(encoding="utf-8"))
    return [
        Trap(
            t["id"],
            t["title"],
            t["status"],
            t["plantable"],
            t["source"],
            t.get("probes", {}),
            t.get("removed_reason", ""),
        )
        for t in data["traps"]
    ]


def plantable_ids(path: Path = CATALOGUE) -> list[int]:
    """Traps that the generator can plant and whose probes reproduced them."""
    return [t.id for t in catalogue(path) if t.plantable and t.status == "reproduced"]


def planted(set_chooser: Chooser, chooser: Chooser, index: int, variants: int, profile: str) -> set[int]:
    """Traps planted in variant `index` of a set.

    Every plantable trap has a home variant in each set, so each set plants every trap at least once.
    The other variants plant it with a fixed chance. Profiles "all" and "none" are synthetic checks.
    """
    ids = plantable_ids()
    if profile == "all":
        return set(ids)
    if profile == "none":
        return set()
    out = set()
    for trap in ids:
        home = set_chooser.number(f"home/{trap}") % variants
        if home == index or chooser.chance(f"plant/{trap}", PLANT_PERCENT):
            out.add(trap)
    return out
