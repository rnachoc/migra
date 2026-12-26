"""Deterministic choices. Every choice hashes (seed, variant, label) with SHA-256.

The random module is not used: its algorithms may change between Python versions, and a hash of a label
does not depend on the order in which choices are made.

Author: Ignacio Rodriguez Caro
"""

import hashlib
from collections.abc import Sequence
from dataclasses import dataclass


@dataclass(frozen=True)
class Chooser:
    """Makes the choices of one variant. The same seed, variant and label give the same choice."""

    seed: int
    variant: str

    def number(self, label: str) -> int:
        """Large number that depends only on the seed, the variant and the label."""
        digest = hashlib.sha256(f"{self.seed}/{self.variant}/{label}".encode()).hexdigest()
        return int(digest, 16)

    def pick[T](self, label: str, options: Sequence[T]) -> T:
        """Picks one of the options."""
        if not options:
            raise ValueError(f"no options for {label}")
        return options[self.number(label) % len(options)]

    def chance(self, label: str, percent: int) -> bool:
        """True in about `percent` of 100 labels."""
        return self.number(label) % 100 < percent

    def sample[T](self, label: str, options: Sequence[T], count: int) -> list[T]:
        """Picks `count` distinct options, keeping their original order."""
        if count > len(options):
            raise ValueError(f"cannot pick {count} of {len(options)} for {label}")
        ranked = sorted(range(len(options)), key=lambda i: (self.number(f"{label}#{i}"), i))
        keep = sorted(ranked[:count])
        return [options[i] for i in keep]

    def between(self, label: str, low: int, high: int) -> int:
        """Picks a number from `low` to `high`, both included."""
        return low + self.number(label) % (high - low + 1)
