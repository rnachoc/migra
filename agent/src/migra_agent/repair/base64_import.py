"""Java 8 to 11: a class that uses java.util.Base64 and does not import it.

The recipe that replaces sun.misc.BASE64Encoder writes the new call and sometimes leaves the import out.
Source: https://docs.oracle.com/javase/8/docs/api/java/util/Base64.html

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import re

from .rule import Change, Rule, change_files
from .workspace import Workspace

_USE = re.compile(r"(?<![\w.])Base64\s*\.\s*get(?:Mime|Url)?(?:Encoder|Decoder)\s*\(")
_KNOWN = re.compile(
    r"^import\s+(?:static\s+)?[\w.]+\.(?:Base64(?:\.\w+)?|\*)\s*;|\b(?:class|interface|enum)\s+Base64\b", re.M
)
_IMPORT = re.compile(r"^import\s+(?!static\b)([\w.]+)\s*;[^\n]*\n", re.M)
_PACKAGE = re.compile(r"^package\s+[\w.]+\s*;[^\n]*\n", re.M)
_NAME = "java.util.Base64"


def convert(source: str) -> str:
    """Add the import in its alphabetical place. A class that can have the name from somewhere else stays as it is."""
    if not _USE.search(source) or _KNOWN.search(source):
        return source
    line = f"import {_NAME};\n"
    imports = list(_IMPORT.finditer(source))
    if not imports:
        package = _PACKAGE.search(source)
        return source if package is None else f"{source[: package.end()]}\n{line}{source[package.end() :]}"
    later = next((found for found in imports if found[1] > _NAME), None)
    position = imports[-1].end() if later is None else later.start()
    return source[:position] + line + source[position:]


def repair(workspace: Workspace) -> Change:
    """Look at every class that names Base64."""
    return change_files(workspace, workspace.files_with("Base64.get", ".java"), convert)


RULE = Rule("base64-import", frozenset({"java-11"}), repair)
