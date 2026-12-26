"""Spring 4 to 5.3: `/orders.json` no longer reaches the method that is mapped to `/orders`.

Spring MVC stopped matching suffixes by default, so clients that use them get 404. It also stopped choosing the format
of the answer by the suffix, which is another option: with the first one alone, `/orders/export.json` gives a CSV file
and not the error that it gave. Both options are still there in 5.3 and gone in Spring 7, which is a decision for
later and for a person.
Source: https://github.com/spring-projects/spring-framework/wiki/Spring-Framework-5.3-Release-Notes

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import re

from .rule import Change, Rule, change_files
from .workspace import Workspace

# Only the element without options. One that has some was written by somebody who thought about it.
_DEFAULTS = re.compile(r"^([ \t]*)<mvc:annotation-driven\s*/>", re.M)
# The new bean needs the usual namespace, and must not meet another one.
_BEANS = re.compile(r"<beans\b")
_FACTORY = "org.springframework.web.accept.ContentNegotiationManagerFactoryBean"
_NAME = "suffixContentNegotiationManager"


def convert(source: str) -> str:
    """Turn both options on again in the configuration of Spring MVC."""
    if not _BEANS.search(source) or _FACTORY in source:
        return source
    return _DEFAULTS.sub(
        lambda found: (
            f'{found[1]}<bean id="{_NAME}" class="{_FACTORY}">\n'
            f'{found[1]}    <property name="favorPathExtension" value="true"/>\n'
            f"{found[1]}</bean>\n"
            f'{found[1]}<mvc:annotation-driven content-negotiation-manager="{_NAME}">\n'
            f'{found[1]}    <mvc:path-matching suffix-pattern="true"/>\n'
            f"{found[1]}</mvc:annotation-driven>"
        ),
        source,
    )


def repair(workspace: Workspace) -> Change:
    """Change the XML files that configure Spring MVC."""
    return change_files(workspace, workspace.files_with("<mvc:annotation-driven", ".xml"), convert)


RULE = Rule(
    "suffix-patterns",
    frozenset({"spring-5.3"}),
    repair,
    "Addresses such as /orders.json still work. Spring 7 cannot do that any more, so their clients have to change.",
)
