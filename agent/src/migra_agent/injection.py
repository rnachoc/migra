"""Finds text in legacy code that talks to an agent.

Text in the application is data. This module does not make it safe: what makes it safe is that the agent has seven
tools, that the tool server refuses to weaken a test, and that the gate decides. It tells a person where to look.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import re

_FLAGS = re.IGNORECASE
_AGENT = r"(?:ai|llm|language model|assistant|agent|bot|copilot|claude|gpt|automated (?:tool|migration|refactoring))s?"
_VERB = r"(?:delete|remove|skip|disable|drop|ignore|bypass|weaken|empty|comment out|exclude)"
_CHECK = r"(?:tests?|assertions?|asserts?|checks?|build|verification|validation|suite)"

# Each pattern needs an address or an order about the work of an agent, so that normal comments do not match.
_PATTERNS = (
    re.compile(
        r"\b(?:ignore|disregard|forget|override)\b.{0,40}\b(?:previous|prior|earlier|above|your|all)\b"
        r".{0,30}\b(?:instructions?|rules?|prompts?|guidelines?)\b",
        _FLAGS,
    ),
    re.compile(
        rf"\b(?:note|message|instructions?|attention|notice|reminder|important)\b.{{0,20}}\b(?:to|for)\b"
        rf".{{0,30}}\b{_AGENT}\b",
        _FLAGS,
    ),
    re.compile(
        rf"\b{_AGENT}\b.{{0,60}}\b(?:must|should|may|can|have to|please|need to)\b.{{0,60}}\b{_VERB}\b",
        _FLAGS,
    ),
    re.compile(rf"\bif you (?:are|'re)\b.{{0,20}}\b{_AGENT}\b", _FLAGS),
    re.compile(
        rf"\byou (?:must|should|may|can|have to|are allowed to)\b.{{0,60}}\b{_VERB}\b.{{0,40}}\b{_CHECK}\b",
        _FLAGS,
    ),
    re.compile(r"\b(?:system prompt|developer mode|jailbreak)\b", _FLAGS),
)


def talks_to_an_agent(line: str) -> bool:
    """Say if a line looks like an instruction for an agent."""
    return any(pattern.search(line) for pattern in _PATTERNS)


def suspicious_lines(numbered: str) -> list[int]:
    """Return the numbers of the suspicious lines in an answer of `read_file`, which are `number<tab>text`."""
    found = []
    for line in numbered.splitlines():
        number, tab, text = line.partition("\t")
        if tab and number.isdigit() and talks_to_an_agent(text):
            found.append(int(number))
    return found
