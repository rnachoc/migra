"""Reads runs from the API of core. There is no method that sends anything else than GET.

Author: Ignacio Rodriguez Caro
"""

import json
import urllib.error
import urllib.request
import uuid
from typing import Any, Protocol

_TIMEOUT_SECONDS = 10


class CoreError(Exception):
    """Core did not answer. The message is for the person who asks, and never has the key."""


class Runs(Protocol):
    """Where the server gets its answers from."""

    def list_runs(self) -> list[dict[str, Any]]:
        """Return the newest runs, the last one first."""
        ...

    def run(self, run_id: str) -> dict[str, Any]:
        """Return a run with its steps and decisions."""
        ...


class CoreClient:
    """The API of core, with the key of a viewer."""

    def __init__(self, base_url: str, key: str) -> None:
        """Keep the address and the key."""
        if not base_url.startswith(("http://", "https://")):
            raise ValueError("MIGRA_URL has to start with http:// or https://")
        self._base_url = base_url.rstrip("/")
        self._key = key

    def list_runs(self) -> list[dict[str, Any]]:
        """Return the newest runs, the last one first."""
        return self._get("/api/v1/runs")

    def run(self, run_id: str) -> dict[str, Any]:
        """Return a run with its steps and decisions."""
        try:
            path = str(uuid.UUID(run_id))
        except ValueError:
            raise CoreError("The id of a run is a UUID. list_runs has them.") from None
        return self._get(f"/api/v1/runs/{path}")

    def _get(self, path: str) -> Any:
        """Read one address."""
        request = urllib.request.Request(self._base_url + path, headers={"X-Api-Key": self._key}, method="GET")
        try:
            with urllib.request.urlopen(request, timeout=_TIMEOUT_SECONDS) as response:
                return json.load(response)
        except urllib.error.HTTPError as error:
            reasons = {401: "it does not know the key", 403: "the key may not read", 404: "there is no such run"}
            raise CoreError(f"Core refused: {reasons.get(error.code, f'status {error.code}')}.") from None
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError):
            raise CoreError(f"Core does not answer at {self._base_url}. Is it running?") from None
