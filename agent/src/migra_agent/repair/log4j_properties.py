"""log4j 1 to 2: the recipe changes the code and the libraries, and leaves `log4j.properties`, which log4j 2 ignores.

Source: https://logging.apache.org/log4j/2.x/migrate-from-log4j1.html

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import re

from .rule import Change, Rule
from .workspace import Workspace

_LEVELS = frozenset({"ALL", "TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL", "OFF"})
_CONSOLE = "org.apache.log4j.ConsoleAppender"
_PATTERN_LAYOUT = "org.apache.log4j.PatternLayout"
_NAME = re.compile(r"[A-Za-z][A-Za-z0-9]*")


class NotKnown(Exception):
    """The file has something that this rule cannot translate. A person or a model has to do it."""


def convert(text: str) -> str:
    """Translate a file with console appenders and levels of loggers. Raises `NotKnown` for anything else."""
    properties = _read(text)
    if "log4j.rootCategory" in properties:
        properties["log4j.rootLogger"] = properties.pop("log4j.rootCategory")
    root = [part.strip() for part in properties.pop("log4j.rootLogger", "").split(",")]
    level, appenders = root[0], root[1:]
    if level.upper() not in _LEVELS or not appenders or not all(_NAME.fullmatch(name) for name in appenders):
        raise NotKnown("the root logger")
    lines = ["status = warn", ""]
    for name in appenders:
        lines += [*_appender(name, properties), ""]
    lines.append(f"rootLogger.level = {level.lower()}")
    lines += [f"rootLogger.appenderRef.{name}.ref = {name}" for name in appenders]
    for number, (key, value) in enumerate(properties.items(), start=1):
        prefix, _, logger = key.partition(".logger.")
        if prefix != "log4j" or not logger or value.upper() not in _LEVELS:
            raise NotKnown(key)
        lines += ["", f"logger.l{number}.name = {logger}", f"logger.l{number}.level = {value.lower()}"]
    return "\n".join(lines) + "\n"


def _read(text: str) -> dict[str, str]:
    """Read the simple form of a properties file: one `key=value` per line and comments."""
    properties = {}
    for line in text.splitlines():
        stripped = line.strip()
        if not stripped or stripped[0] in "#!":
            continue
        key, separator, value = stripped.partition("=")
        if not separator or stripped.endswith("\\"):
            raise NotKnown("a line that is not key=value")
        properties[key.strip()] = value.strip()
    return properties


def _appender(name: str, properties: dict[str, str]) -> list[str]:
    """Translate an appender to the console with a pattern, and take its keys away."""
    base = f"log4j.appender.{name}"
    if properties.pop(base, None) != _CONSOLE or properties.pop(f"{base}.layout", None) != _PATTERN_LAYOUT:
        raise NotKnown(base)
    pattern = properties.pop(f"{base}.layout.ConversionPattern", "%m%n")
    target = properties.pop(f"{base}.Target", "System.out")
    return [
        f"appender.{name}.type = Console",
        f"appender.{name}.name = {name}",
        f"appender.{name}.target = {'SYSTEM_ERR' if target == 'System.err' else 'SYSTEM_OUT'}",
        f"appender.{name}.layout.type = PatternLayout",
        f"appender.{name}.layout.pattern = {pattern}",
    ]


def repair(workspace: Workspace) -> Change:
    """Write a `log4j2.properties` next to each `log4j.properties` and delete the old file."""
    before: dict[str, str] = {}
    after: dict[str, str | None] = {}
    for path in workspace.files_named("log4j.properties"):
        text = workspace.read(path)
        if text is None:
            continue
        try:
            converted = convert(text)
        except NotKnown:
            continue
        before[path] = text
        after[path] = None
        after[path.removesuffix("log4j.properties") + "log4j2.properties"] = converted
    return Change(before, after)


RULE = Rule("log4j-properties", frozenset({"log4j-2"}), repair)
