"""Removes the old library from the build when nothing names it any more.

A recipe that replaces a library can leave its declaration when it could not finish the code. The step is not done while
the application still ships the old library.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import re

from .rule import Change, Rule, change_files
from .workspace import Workspace

# For each step: the group, the artifact and the package of the library that has to go.
_OLD: dict[str, tuple[str, str, str]] = {
    "commons-lang-3": ("commons-lang", "commons-lang", "org.apache.commons.lang."),
    "java-time": ("joda-time", "joda-time", "org.joda.time"),
    "log4j-2": ("log4j", "log4j", "org.apache.log4j"),
}
# One dependency with its line. The body cannot reach into the next one.
_DEPENDENCY = re.compile(r"[ \t]*<dependency>(?:(?!</?dependency>).)*</dependency>[ \t]*\n?", re.S)
_EXCLUSIONS = re.compile(r"<exclusions>.*?</exclusions>", re.S)


def remove(pom: str, group: str, artifact: str) -> str:
    """Remove every declaration of a library. An exclusion that names it stays."""

    def keep(match: re.Match[str]) -> str:
        """Return nothing for a declaration of the library."""
        own = _EXCLUSIONS.sub("", match[0])
        names = (("groupId", group), ("artifactId", artifact))
        return (
            "" if all(re.search(rf"<{tag}>\s*{re.escape(value)}\s*</{tag}>", own) for tag, value in names) else match[0]
        )

    return _DEPENDENCY.sub(keep, pom)


def rule_for(step: str) -> Rule:
    """Create the rule of one step."""
    group, artifact, package = _OLD[step]

    def repair(workspace: Workspace) -> Change:
        """Look for the package first. While something names it, the library is needed."""
        if workspace.files_with(package):
            return Change()
        poms = workspace.files_with(f"<artifactId>{artifact}</artifactId>", "pom.xml")
        return change_files(workspace, poms, lambda pom: remove(pom, group, artifact))

    return Rule(f"unused-library-{artifact}", frozenset({step}), repair)


RULES: tuple[Rule, ...] = tuple(rule_for(step) for step in _OLD)
