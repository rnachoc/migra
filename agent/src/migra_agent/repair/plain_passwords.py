"""Spring Security 4 to 5: users in memory whose passwords are kept as they are.

Spring Security 5 wants to know how each stored password is encoded, and answers 500 to every login when it does not.
`NoOpPasswordEncoder` says "not encoded", which is what version 4 assumed. The passwords are as safe or unsafe as they
were.

The prefix `{noop}` says the same and is not enough. Since 5.1 the first login of a user with it replaces the password
in memory by its bcrypt hash (`DaoAuthenticationProvider.createSuccessAuthentication`). From then on every request with
basic authentication computes a hash that is slow on purpose. The latency rule of the gate found that.
Source: https://docs.spring.io/spring-security/reference/features/authentication/password-storage.html

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import re

from .rule import Change, Rule, change_files
from .workspace import Workspace

_USERS = re.compile(r"\binMemoryAuthentication\(\s*\)")
_WITH_ENCODING = re.compile(r'\.\s*password\s*\(\s*"\{')
_FIRST_IMPORT = re.compile(r"^import ", re.M)
_ENCODER = "org.springframework.security.crypto.password.NoOpPasswordEncoder"


def convert(source: str) -> str:
    """Name the encoder of the users in memory. If one password says how it is encoded, the class stays as it is."""
    if not _USERS.search(source) or _WITH_ENCODING.search(source):
        return source
    first = _FIRST_IMPORT.search(source)
    name = _ENCODER.rsplit(".", 1)[-1] if first else _ENCODER
    text = _USERS.sub(lambda users: f"{users[0]}.passwordEncoder({name}.getInstance())", source)
    return text if first is None else text[: first.start()] + f"import {_ENCODER};\n" + text[first.start() :]


def repair(workspace: Workspace) -> Change:
    """Leave an application that names an encoder alone: there the passwords are not plain."""
    if workspace.files_with("PasswordEncoder", ".java"):
        return Change()
    return change_files(workspace, workspace.files_with("inMemoryAuthentication(", ".java"), convert)


RULE = Rule(
    "plain-passwords",
    frozenset({"spring-5.3"}),
    repair,
    "The passwords of the users in memory were not encoded before, and they still are not. NoOpPasswordEncoder is "
    "deprecated because of that. A better encoder is a change of behavior: each request gets slower.",
)
