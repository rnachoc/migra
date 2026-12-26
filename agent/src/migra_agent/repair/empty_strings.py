"""commons-lang 2 to 3: `isAlpha("")`, `isNumeric("")` and `isAlphanumeric("")` were true, and now they are false.

The recipe only changes the package, so the build stays green and an empty field gets another answer.
Source: https://commons.apache.org/proper/commons-lang/article3_0.html

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import re

from .rule import Change, Rule, change_files
from .workspace import Workspace

# Only an argument that can be read twice without any effect: a name, a field or a getter.
_CALL = re.compile(r"\bStringUtils\.(isAlpha|isNumeric|isAlphanumeric)\(\s*([A-Za-z_][\w.]*(?:\(\))?)\s*\)")


def convert(source: str) -> str:
    """Accept the empty string again in each call. One that was converted before stays as it is."""

    def accept_empty(call: re.Match[str]) -> str:
        """Write one call again, unless the check for the empty string is there."""
        check = f'"".equals({call[2]}) || '
        return call[0] if source[: call.start()].endswith(check) else f"({check}StringUtils.{call[1]}({call[2]}))"

    return _CALL.sub(accept_empty, source)


def repair(workspace: Workspace) -> Change:
    """Change the classes that use StringUtils of commons-lang 3."""
    return change_files(workspace, workspace.files_with("org.apache.commons.lang3.StringUtils", ".java"), convert)


RULE = Rule(
    "empty-strings",
    frozenset({"commons-lang-3"}),
    repair,
    "An empty string is still accepted where commons-lang 2 accepted it. Somebody may want to refuse it.",
)
