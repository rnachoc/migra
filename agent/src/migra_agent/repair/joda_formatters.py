"""Joda-Time to java.time: the recipe changes the types and leaves some formatters, so the code does not compile.

Sometimes it only renames the factory of the formatter. Then `print` stays, which `java.time` does not have, and the
pattern `xxxx-ww` stays, which is not a week there but the offset of a time zone.

The ISO week is a trap: the pattern `YYYY-ww` of java.time depends on the locale. `IsoFields` does not.

A wrong date is another one. Joda-Time refuses it with an `IllegalArgumentException`, which many applications turn into
an answer for the client. The exception of java.time is not one of those, so the client would get an
error of the server.
Sources: https://www.joda.org/joda-time/apidocs/org/joda/time/format/ISODateTimeFormat.html and
https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/time/temporal/IsoFields.html

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import re

from .rule import Change, Rule, change_files
from .workspace import Workspace

_YEAR = "appendValue(IsoFields.WEEK_BASED_YEAR, 4, 10, SignStyle.EXCEEDS_PAD)"
_WEEK = "appendValue(IsoFields.WEEK_OF_WEEK_BASED_YEAR, 2)"
_CHAR = "appendLiteral('{}')"
_FACTORY = re.compile(r"\bISODateTimeFormat\s*\.\s*(weekyearWeek|weekyear|date|basicDate)\s*\(\s*\)")
_FOR_PATTERN = re.compile(r"\bDateTimeFormat(?:ter)?\s*\.\s*(?:forPattern|ofPattern)\s*\(\s*\"([^\"\\]*)\"\s*\)")
_FORMATTER_FIELD = re.compile(r"\bDateTimeFormatter\s+(\w+)\s*[=;,)]")
_JODA_IMPORT = re.compile(
    r"^import org\.joda\.time\.format\.(?:ISODateTimeFormat|DateTimeFormat|DateTimeFormatter);\n", re.M
)
_PARSE = re.compile(r"\bLocalDate\s*\.\s*parse\s*\(\s*(\w+)\s*\)")
_PARSE_METHOD = """
    /** Refuses a wrong date with the exception that Joda-Time used. */
    private static LocalDate parseDate(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(e.getMessage());
        }
    }
"""
_WEEK_TOKENS = re.compile(r"xxxx|ww|'([^']*)'|([^A-Za-z'])")


def _builder(parts: list[str]) -> str:
    """Write a formatter made of parts."""
    return "new DateTimeFormatterBuilder()" + "".join(f".{part}" for part in parts) + ".toFormatter(Locale.ROOT)"


_ISO = {
    "weekyearWeek": _builder([_YEAR, _CHAR.format("-"), _CHAR.format("W"), _WEEK]),
    "weekyear": _builder([_YEAR]),
    "date": "DateTimeFormatter.ISO_LOCAL_DATE",
    "basicDate": "DateTimeFormatter.BASIC_ISO_DATE",
}


def _week_pattern(pattern: str) -> str | None:
    """Translate a Joda pattern of ISO year and week. Other patterns return None and stay for somebody else."""
    if "xxxx" not in pattern or "ww" not in pattern:
        return None
    parts, position = [], 0
    while position < len(pattern):
        match = _WEEK_TOKENS.match(pattern, position)
        if match is None:
            return None
        if match[0] in ("xxxx", "ww"):
            parts.append(_YEAR if match[0] == "xxxx" else _WEEK)
        else:
            parts += [_CHAR.format(character) for character in (match[1] or match[2] or "")]
        position = match.end()
    return _builder(parts)


def convert(source: str) -> str:
    """Rewrite the formatters of one class, and the calls of `print` on them."""
    text = _FACTORY.sub(lambda match: _ISO[match[1]], source)
    text = _FOR_PATTERN.sub(lambda match: _week_pattern(match[1]) or match[0], text)
    for name in dict.fromkeys(_FORMATTER_FIELD.findall(text)):
        text = re.sub(rf"\b{name}\s*\.\s*print\s*\(", f"{name}.format(", text)
    if text == source:
        return source
    if not re.search(r"\b(?:ISODateTimeFormat|DateTimeFormat)\s*\.", text):
        text = _JODA_IMPORT.sub("", text)
    text = _keep_exception(text)
    for name, used in (
        ("java.time.format.DateTimeFormatter", "DateTimeFormatter"),
        ("java.time.format.DateTimeFormatterBuilder", "DateTimeFormatterBuilder"),
        ("java.time.format.DateTimeParseException", "DateTimeParseException"),
        ("java.time.format.SignStyle", "SignStyle"),
        ("java.time.temporal.IsoFields", "IsoFields"),
        ("java.util.Locale", "Locale"),
    ):
        text = _with_import(text, name, used)
    return text


def _keep_exception(source: str) -> str:
    """Let a class that came from Joda-Time refuse a wrong date as before. A class with a method of that name stays."""
    end = source.rfind("}")
    if not _PARSE.search(source) or re.search(r"\bparseDate\b", source) or end < 0:
        return source
    return _PARSE.sub(r"parseDate(\1)", source[:end]) + _PARSE_METHOD + source[end:]


def _with_import(source: str, name: str, used: str) -> str:
    """Add an import after the package if the class uses the type and does not have it."""
    if f"import {name};" in source or not re.search(rf"\b{used}\b", source):
        return source
    first = re.search(r"^import ", source, re.M)
    if first is None:
        return source
    return source[: first.start()] + f"import {name};\n" + source[first.start() :]


def repair(workspace: Workspace) -> Change:
    """Rewrite every class that still names a formatter of Joda-Time, or that uses one of java.time in the old way."""
    left = workspace.files_with("org.joda.time.format", ".java")
    renamed = workspace.files_with("java.time.format.DateTimeFormatter", ".java")
    return change_files(workspace, list(dict.fromkeys(left + renamed)), convert)


RULE = Rule("joda-formatters", frozenset({"java-time"}), repair)
