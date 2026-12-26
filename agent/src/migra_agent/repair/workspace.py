"""Reads and changes files of the application through the tools, for rules that work on whole files.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import difflib
import re
from collections.abc import Mapping

from ..session import ToolSession
from ..tool_client import ToolResult

_HEADER = re.compile(r".*, lines (\d+) to (\d+) of (\d+)")
_MATCH = re.compile(r"(.+?):(\d+): (.*)")


class Workspace:
    """The files as text. Nothing is written until `apply`."""

    def __init__(self, session: ToolSession) -> None:
        """Work through the session, so that every call counts."""
        self._session = session

    def read(self, path: str) -> str | None:
        """Return the content of a text file, or None if it cannot be read."""
        lines: list[str] = []
        while True:
            result = self._session.call("read_file", path=path, offset=len(lines) + 1)
            if result.refused:
                return None
            header, _, body = result.text.partition("\n")
            match = _HEADER.fullmatch(header)
            if match is None:
                return ""
            lines += [line.partition("\t")[2] for line in body.split("\n")]
            if len(lines) >= int(match[3]) or int(match[2]) < int(match[1]):
                return "".join(line + "\n" for line in lines)

    def files_with(self, text: str, suffix: str = "") -> list[str]:
        """Return the paths of the files that have a text, in order and without repeats."""
        result = self._session.call("search_code", text=text)
        if result.refused:
            return []
        matches = (_MATCH.match(line) for line in result.text.split("\n"))
        paths = [match[1] for match in matches if match is not None and match[1].endswith(suffix)]
        return list(dict.fromkeys(paths))

    def files_named(self, name: str) -> list[str]:
        """Return the paths of the files with a name, in any directory."""
        result = self._session.call("list_files")
        return [path for path in result.text.split("\n") if path == name or path.endswith("/" + name)]

    def apply(self, before: Mapping[str, str], after: Mapping[str, str | None]) -> ToolResult:
        """Send one patch. A path that is not in `before` is a new file, and None in `after` deletes one."""
        return self._session.call("apply_patch", unified_diff=unified_diff(before, after))


def unified_diff(before: Mapping[str, str], after: Mapping[str, str | None]) -> str:
    """Write the difference as `git diff` does."""
    parts = []
    for path, new in after.items():
        old = before.get(path)
        lines = difflib.unified_diff(
            [] if old is None else old.splitlines(keepends=True),
            [] if new is None else new.splitlines(keepends=True),
            "/dev/null" if old is None else f"a/{path}",
            "/dev/null" if new is None else f"b/{path}",
        )
        body = "".join(lines)
        if body:
            parts.append(f"diff --git a/{path} b/{path}\n{body}")
    return "".join(parts)
