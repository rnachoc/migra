"""Telemetry of an attempt: identifiers, counts and timings. Never code, never a prompt, never an answer.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import re
import time
from collections.abc import Callable
from typing import TextIO

# A value is a number or a short name, such as a tool or a path. Anything else could be code.
_SAFE_TEXT = re.compile(r"[A-Za-z0-9_./:$@+\- ]{0,300}")


class EventLog:
    """Writes one JSON object per line."""

    def __init__(self, out: TextIO, step_id: str, attempt: int, clock: Callable[[], float] = time.time) -> None:
        """Keep what every event has in common."""
        self._out = out
        self._common = {"step": step_id, "attempt": attempt}
        self._clock = clock

    def write(self, event: str, **values: int | str) -> None:
        """Write an event. Text that could be code is replaced, so that a mistake here does not leak anything."""
        safe = {
            name: value if isinstance(value, int) or _SAFE_TEXT.fullmatch(value) else "(removed)"
            for name, value in values.items()
        }
        line = {"time": round(self._clock(), 3), "event": event, **self._common, **safe}
        self._out.write(json.dumps(line) + "\n")
        self._out.flush()
