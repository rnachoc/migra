"""Spring Security 4 to 5: users in memory whose passwords are kept as they are.

Spring Security 5 wants to know how each stored password is encoded, and answers 500 to every login when it does not.
The prefix `{noop}` says "not encoded", which is what version 4 assumed. The passwords are as safe or unsafe as before.
Source: https://docs.spring.io/spring-security/reference/features/authentication/password-storage.html

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import re

from .rule import Change, Rule, change_files
from .workspace import Workspace

_PASSWORD = re.compile(r"\.\s*password\s*\(")
_SIMPLE = re.compile(r'[\w.]+(?:\[\w+\])?(?:\(\))?|"[^"\\]*"')
_PREFIX = '"{noop}"'


def _end_of_argument(source: str, start: int) -> int | None:
    """Return the position of the parenthesis that closes a call, or None if there are quotes that hide it."""
    depth, position, quoted = 1, start, False
    while position < len(source):
        character = source[position]
        if character == "\\":
            position += 1
        elif character == '"':
            quoted = not quoted
        elif character == "'" and not quoted:
            return None
        elif not quoted and character in "()":
            depth += 1 if character == "(" else -1
            if depth == 0:
                return position
        position += 1
    return None


def convert(source: str) -> str:
    """Put the prefix before each password of a class that has users in memory."""
    if "inMemoryAuthentication(" not in source:
        return source
    result, position = "", 0
    for match in _PASSWORD.finditer(source):
        end = _end_of_argument(source, match.end())
        if end is None:
            return source
        argument = source[match.end() : end].strip()
        if not argument or argument.startswith('"{'):
            continue
        value = argument if _SIMPLE.fullmatch(argument) else f"({argument})"
        result += source[position : match.end()] + f"{_PREFIX} + {value}"
        position = end
    return result + source[position:]


def repair(workspace: Workspace) -> Change:
    """Leave an application that names an encoder alone: there the passwords are not plain."""
    if workspace.files_with("PasswordEncoder", ".java"):
        return Change()
    return change_files(workspace, workspace.files_with("inMemoryAuthentication(", ".java"), convert)


RULE = Rule(
    "plain-passwords",
    frozenset({"spring-5.3"}),
    repair,
    "The passwords of the users in memory were not encoded before, and they still are not.",
)
