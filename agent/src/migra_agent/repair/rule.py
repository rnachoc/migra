"""What a rule of the repairer is.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

from collections.abc import Callable, Mapping
from dataclasses import dataclass, field

from .workspace import Workspace


@dataclass(frozen=True, slots=True)
class Change:
    """New contents of some files. None deletes a file. `before` has the contents that the rule read."""

    before: Mapping[str, str] = field(default_factory=dict)
    after: Mapping[str, str | None] = field(default_factory=dict)

    def __bool__(self) -> bool:
        """Say if there is anything to change."""
        return any(self.before.get(path) != new for path, new in self.after.items())


@dataclass(frozen=True, slots=True)
class Rule:
    """A repair of one known problem. It returns an empty change when the problem is not there or it is not sure.

    `remark` is something that the person who reviews the step has to know.
    """

    name: str
    steps: frozenset[str]
    repair: Callable[[Workspace], Change]
    remark: str = ""


def change_files(workspace: Workspace, paths: list[str], edit: Callable[[str], str]) -> Change:
    """Apply the same edit to some files and keep the ones that it changed."""
    before = {path: text for path in paths if (text := workspace.read(path)) is not None}
    after = {path: edited for path, text in before.items() if (edited := edit(text)) != text}
    return Change({path: before[path] for path in after}, after)
