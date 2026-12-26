"""Maven gate: the only service the sandbox network can reach (ADR 0004, ADR 0009).

It stands in front of Reposilite, because Reposilite can only allow path prefixes and does not log
which step asked. The gate allows exact coordinates, ties every request to a step through a random
token that lives as long as one sandbox run, and writes one JSON line per request. The line comes
before the file: when the log cannot be written, nothing is served.

    GET /<token>/<group path>/<artifact>/<version>/<file>
    GET /<token>/<group path>/<artifact>/maven-metadata.xml

The second form is the list of versions of an artifact. The gate writes it from the allowlist and never
asks the upstream for it. So whoever looks for the newest version gets the newest allowed one, and gets
the same answer tomorrow (ADR 0014).

Everything that is not on the allowlist is refused before any request leaves for the upstream.
Standard library only. Paths and limits come from the environment, see `main`.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import contextlib
import hashlib
import http.client
import json
import os
import re
import socket
import sys
import threading
from collections import Counter
from collections.abc import Iterable
from dataclasses import dataclass
from datetime import UTC, datetime
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

UPSTREAM_REPOSITORY = "releases"
HEALTH_PATH = "/healthz"
UNKNOWN_TOKEN = "unknown-token"
DEFAULT_MAX_REQUESTS_PER_KEY = 20_000
MAX_CONNECTIONS_PER_CLIENT = 32
UPSTREAM_TIMEOUT_SECONDS = 60
CLIENT_TIMEOUT_SECONDS = 60
CHUNK_BYTES = 64 * 1024
MAX_STEP_ID_BYTES = 128
MAX_LOGGED_PATH = 512

_PART = r"[A-Za-z0-9_][A-Za-z0-9._+-]*"
_COORDINATES = re.compile(rf"{_PART}(?::{_PART}){{2,3}}")
_REQUEST_PATH = re.compile(rf"/([0-9a-f]{{32}})/({_PART}(?:/{_PART})*)")
# A signature is a list of the classes of a JDK. Old builds check with it that they do not use newer ones.
_FILE_SUFFIX = re.compile(
    r"(?:-(?P<classifier>[A-Za-z0-9._-]+))?\.(?:pom|jar|signature)(?:\.(?:sha1|md5|sha256|sha512))?"
)
_METADATA_PATH = re.compile(rf"({_PART}(?:/{_PART})*)/({_PART})/maven-metadata\.xml(\.sha1)?")
_TOKEN = re.compile(r"[0-9a-f]{32}")
_STEP_ID = re.compile(r"[a-z0-9][a-z0-9-]{0,63}")


@dataclass(frozen=True, slots=True)
class Coordinates:
    """Maven coordinates of one artifact. The classifier is None for the main jar and for the pom."""

    group: str
    artifact: str
    version: str
    classifier: str | None = None

    def __str__(self) -> str:
        """Return `group:artifact:version[:classifier]`, the form of the allowlist and of the log."""
        parts = (self.group, self.artifact, self.version, self.classifier)
        return ":".join(part for part in parts if part is not None)


def parse_repository_path(path: str) -> Coordinates | None:
    """Read the coordinates of a file in the standard Maven layout, or None if it is not such a file."""
    segments = path.split("/")
    if len(segments) < 4:
        return None
    *group, artifact, version, file = segments
    if any("." in segment for segment in group):
        # `org.example/x` and `org/example/x` would give the same coordinates for two different files.
        return None
    prefix = f"{artifact}-{version}"
    if not file.startswith(prefix):
        return None
    suffix = _FILE_SUFFIX.fullmatch(file.removeprefix(prefix))
    if suffix is None:
        return None
    return Coordinates(".".join(group), artifact, version, suffix["classifier"])


@dataclass(frozen=True, slots=True)
class Allowlist:
    """Exact coordinates, one `group:artifact:version[:classifier]` per line."""

    entries: frozenset[Coordinates]

    @classmethod
    def parse(cls, lines: Iterable[str]) -> Allowlist:
        """Read an allowlist. Empty lines and lines that start with `#` are skipped."""
        stripped = (line.rstrip("\r\n") for line in lines)
        return cls(frozenset(cls._entry(line) for line in stripped if line and not line.startswith("#")))

    @staticmethod
    def _entry(line: str) -> Coordinates:
        """Read one line. A line in any other form is an error, so that a typo cannot be missed."""
        if not _COORDINATES.fullmatch(line):
            raise ValueError(f"bad allowlist line: {line!r}")
        return Coordinates(*line.split(":"))

    def match(self, path: str) -> Coordinates | None:
        """Return the coordinates of an allowed file, or None. A classifier must be listed by name."""
        coordinates = parse_repository_path(path)
        if coordinates is None:
            return None
        if coordinates in self.entries:
            return coordinates
        # Maven always reads the pom first, also when only a classified jar is listed.
        is_pom = path.endswith(".pom") or ".pom." in path.rsplit("/", 1)[-1]
        if is_pom and coordinates.classifier is None and self._lists_version(coordinates):
            return coordinates
        return None

    def metadata(self, path: str) -> bytes | None:
        """Return the version list of an artifact with the allowed versions, or None if no version is allowed."""
        request = _METADATA_PATH.fullmatch(path)
        if request is None or "." in request[1]:
            return None
        group, artifact = request[1].replace("/", "."), request[2]
        versions = sorted({e.version for e in self.entries if (e.group, e.artifact) == (group, artifact)})
        if not versions:
            return None
        listed = "".join(f"<version>{version}</version>" for version in versions)
        # Nothing here needs escaping: _PART has no character with a meaning in XML.
        content = (
            f"<metadata><groupId>{group}</groupId><artifactId>{artifact}</artifactId>"
            f"<versioning><versions>{listed}</versions></versioning></metadata>\n"
        ).encode("ascii")
        return hashlib.sha1(content, usedforsecurity=False).hexdigest().encode("ascii") if request[3] else content

    def _lists_version(self, wanted: Coordinates) -> bool:
        """Tell if this version is listed, with any classifier."""
        key = (wanted.group, wanted.artifact, wanted.version)
        return any((entry.group, entry.artifact, entry.version) == key for entry in self.entries)


@dataclass(frozen=True, slots=True)
class StepTokens:
    """Tokens of the running sandboxes: one file per token, with the step id as content.

    `sandbox/run.sh` creates the file before the container starts and deletes it at the end. The
    directory is never mounted in a sandbox, so a step cannot read or guess the token of another.
    """

    directory: Path

    def step_of(self, token: str) -> str | None:
        """Return the id of the step that owns the token, or None if no running sandbox has it."""
        if not _TOKEN.fullmatch(token):
            return None
        try:
            with (self.directory / token).open("rb") as file:
                step = file.read(MAX_STEP_ID_BYTES).decode("ascii", errors="replace").strip()
        except FileNotFoundError:
            return None
        except OSError as error:
            sys.stderr.write(f"cannot read a step token: {type(error).__name__}\n")
            return None
        return step if _STEP_ID.fullmatch(step) else None


class LogUnavailableError(Exception):
    """The download log cannot be written."""


class DownloadLog:
    """Append-only JSON lines: identifiers, counts and times, never content."""

    def __init__(self, path: Path) -> None:
        """Keep the path of the log. The file is opened for each line, so it can be moved away."""
        self._path = path
        self._lock = threading.Lock()

    def write(self, **fields: object) -> None:
        """Add one line with the current time in UTC and these fields."""
        now = datetime.now(UTC).isoformat(timespec="milliseconds").replace("+00:00", "Z")
        self._append(json.dumps({"time": now, **fields}) + "\n")

    def check(self) -> None:
        """Raise LogUnavailableError if the log cannot be opened for writing."""
        self._append("")

    def _append(self, text: str) -> None:
        """Add text to the file, one thread at a time."""
        try:
            with self._lock, self._path.open("a", encoding="utf-8") as file:
                file.write(text)
        except OSError as error:
            raise LogUnavailableError(type(error).__name__) from error


class RequestBudget:
    """Counts requests per key, so one sandbox cannot flood the log or the upstream."""

    def __init__(self, limit: int) -> None:
        """Start with no request used. `limit` is the number of requests for each key."""
        self._limit = limit
        self._used: Counter[str] = Counter()
        self._lock = threading.Lock()

    def spend(self, key: str) -> int:
        """Use one request. Returns 0 while inside the budget, 1 for the first one over it, then 2."""
        with self._lock:
            self._used[key] = min(self._used[key] + 1, self._limit + 2)
            return max(0, self._used[key] - self._limit)


@dataclass(frozen=True, slots=True)
class GateConfig:
    """Everything a request handler needs to know."""

    allowlist: Allowlist
    tokens: StepTokens
    log: DownloadLog
    upstream_host: str
    upstream_port: int
    max_requests_per_key: int = DEFAULT_MAX_REQUESTS_PER_KEY


class GateHandler(BaseHTTPRequestHandler):
    """Answers GET and HEAD only. The base class refuses every other method through `send_error`."""

    protocol_version = "HTTP/1.1"
    server_version = "migra-maven-gate"
    sys_version = ""
    timeout = CLIENT_TIMEOUT_SECONDS
    config: GateConfig
    budget: RequestBudget
    _headers_sent = False

    def handle_one_request(self) -> None:
        """Handle a request. When the log cannot be written, answer 503 and serve nothing."""
        self._headers_sent = False
        try:
            super().handle_one_request()
        except LogUnavailableError as error:
            sys.stderr.write(f"download log unavailable: {error}\n")
            self.close_connection = True
            if not self._headers_sent:
                self._answer(HTTPStatus.SERVICE_UNAVAILABLE, "download log unavailable")

    def do_GET(self) -> None:
        """Check the request, the token, the budget and the allowlist, in this order, and then forward it."""
        if self.headers.get("Content-Length", "0") != "0" or "Transfer-Encoding" in self.headers:
            # Nobody reads the body, so it would be taken for the next request.
            self.send_error(HTTPStatus.BAD_REQUEST)
            return
        if self.path == HEALTH_PATH:
            self.config.log.check()
            self._answer(HTTPStatus.OK)
            return
        request = _REQUEST_PATH.fullmatch(self.path)
        if request is None:
            self._refuse_malformed(HTTPStatus.FORBIDDEN)
            return
        token, path = request.groups()
        step = self.config.tokens.step_of(token)
        if step is None:
            if self._inside_budget(f"{UNKNOWN_TOKEN} {self.client_address[0]}", None):
                self.config.log.write(step=None, decision=UNKNOWN_TOKEN)
                self._answer(HTTPStatus.FORBIDDEN, "unknown step token")
        elif self._inside_budget(token, step):
            coordinates = self.config.allowlist.match(path)
            if coordinates:
                self._forward(step, coordinates, path)
            elif metadata := self.config.allowlist.metadata(path):
                self.config.log.write(step=step, decision="versions", path=path[:MAX_LOGGED_PATH])
                self._send(metadata)
            else:
                self.config.log.write(step=step, decision="denied", path=path[:MAX_LOGGED_PATH])
                self._answer(HTTPStatus.FORBIDDEN, "not in the Migra allowlist")

    do_HEAD = do_GET

    def send_error(self, code: int, message: str | None = None, explain: str | None = None) -> None:
        """Called by the base class for bad request lines, bad headers and unknown methods."""
        self.close_connection = True
        self._refuse_malformed(HTTPStatus(code))

    def _refuse_malformed(self, status: HTTPStatus) -> None:
        """Log and answer a request that is not in the known form."""
        if self._inside_budget(f"malformed {self.client_address[0]}", None):
            # Without the path: it is not in the known form, so it can hold a token.
            self.config.log.write(step=None, decision="malformed", status=status)
            self._answer(status, "malformed request")

    def _inside_budget(self, key: str, step: str | None) -> bool:
        """Spend one request. Over the budget, answer it here and log only the first refusal."""
        over_budget = self.budget.spend(key)
        if over_budget == 1:
            self.config.log.write(step=step, decision="over-budget")
        if over_budget:
            self._answer(HTTPStatus.TOO_MANY_REQUESTS, "request budget spent")
        return not over_budget

    def _forward(self, step: str, coordinates: Coordinates, path: str) -> None:
        """Ask the upstream for an allowed file and pass on its answer."""
        event = {"step": step, "coordinates": str(coordinates), "file": path.rsplit("/", 1)[-1]}
        upstream = http.client.HTTPConnection(
            self.config.upstream_host, self.config.upstream_port, timeout=UPSTREAM_TIMEOUT_SECONDS
        )
        try:
            try:
                # GET also for HEAD: Reposilite then caches the file for the GET that follows.
                upstream.request("GET", f"/{UPSTREAM_REPOSITORY}/{path}")
                response = upstream.getresponse()
            except (OSError, http.client.HTTPException) as error:
                self.config.log.write(**event, decision="upstream-error", error=type(error).__name__)
                self._answer(HTTPStatus.BAD_GATEWAY)
            else:
                self._relay(response, event)
        finally:
            upstream.close()

    def _relay(self, response: http.client.HTTPResponse, event: dict[str, str]) -> None:
        """Turn the answer of the upstream into ours, and log it before the first byte is sent."""
        length = response.getheader("Content-Length", "")
        if response.status == HTTPStatus.NOT_FOUND:
            self.config.log.write(**event, decision="allowed", status=404, bytes=0)
            self._answer(HTTPStatus.NOT_FOUND)
        elif response.status != HTTPStatus.OK or not length.isdecimal():
            # Redirects land here too: following one would let the upstream pick another host.
            self.config.log.write(**event, decision="upstream-error", status=response.status, bytes=0)
            self._answer(HTTPStatus.BAD_GATEWAY)
        else:
            expected = 0 if self.command == "HEAD" else int(length)
            self.config.log.write(**event, decision="allowed", status=200, bytes=expected)
            sent = self._stream(response, int(length), expected)
            if sent != expected:
                # Either side left. The client sees a cut connection instead of a short file.
                self.close_connection = True
                self.config.log.write(**event, decision="incomplete", status=200, bytes=sent)

    def _stream(self, response: http.client.HTTPResponse, length: int, expected: int) -> int:
        """Send the headers and `expected` bytes. Returns the bytes sent, fewer if either side leaves."""
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Length", str(length))
        self.send_header("Content-Type", "application/octet-stream")
        sent = 0
        with contextlib.suppress(OSError, http.client.HTTPException):
            self.end_headers()
            while sent < expected and (chunk := response.read(min(CHUNK_BYTES, expected - sent))):
                self.wfile.write(chunk)
                sent += len(chunk)
        return sent

    def end_headers(self) -> None:
        """Send the headers, and remember it: after this no other status can be sent."""
        self._headers_sent = True
        super().end_headers()

    def _send(self, content: bytes) -> None:
        """Send content that the gate wrote itself."""
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Length", str(len(content)))
        self.send_header("Content-Type", "application/xml")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(content)

    def _answer(self, status: HTTPStatus, reason: str | None = None) -> None:
        """Send a status with an empty body."""
        self.send_response(status, reason)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def log_message(self, format: str, *args: object) -> None:
        """Silence the default access log. It prints raw request lines, and those hold tokens."""


class GateServer(ThreadingHTTPServer):
    """One thread per connection, with a limit per client, so one sandbox cannot take them all."""

    daemon_threads = True
    request_queue_size = 64

    def __init__(self, address: tuple[str, int], handler: type[GateHandler]) -> None:
        """Bind the address. No client has an open connection yet."""
        self._open: Counter[str] = Counter()
        self._open_lock = threading.Lock()
        super().__init__(address, handler)

    def process_request(self, request: socket.socket, client_address: tuple[str, int]) -> None:
        """Start a thread for the connection, or close it if the client has too many."""
        with self._open_lock:
            refused = self._open[client_address[0]] >= MAX_CONNECTIONS_PER_CLIENT
            if not refused:
                self._open[client_address[0]] += 1
        if refused:
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except RuntimeError:
            # No thread could start, so process_request_thread will not give the place back.
            self._release(client_address[0])
            raise

    def process_request_thread(self, request: socket.socket, client_address: tuple[str, int]) -> None:
        """Handle the connection in its own thread, and give its place back at the end."""
        try:
            super().process_request_thread(request, client_address)
        finally:
            self._release(client_address[0])

    def _release(self, client: str) -> None:
        """Give back the place of one connection of this client."""
        with self._open_lock:
            self._open[client] -= 1
            if self._open[client] <= 0:
                del self._open[client]

    def handle_error(self, request: socket.socket, client_address: tuple[str, int]) -> None:
        """A client that leaves is normal, and must not fill the container log with stack traces."""
        if not isinstance(sys.exception(), OSError):
            super().handle_error(request, client_address)


def create_server(config: GateConfig, address: tuple[str, int]) -> GateServer:
    """Create a server with its own configuration and request budget. It does not serve yet."""
    attributes = {"config": config, "budget": RequestBudget(config.max_requests_per_key)}
    return GateServer(address, type("ConfiguredGateHandler", (GateHandler,), attributes))


def main() -> None:
    """Start the gate with the paths and limits of the environment."""
    entries: frozenset[Coordinates] = frozenset()
    for name in os.environ["GATE_ALLOWLISTS"].split(":"):
        with Path(name).open(encoding="utf-8") as lines:
            entries |= Allowlist.parse(lines).entries
    config = GateConfig(
        allowlist=Allowlist(entries),
        tokens=StepTokens(Path(os.environ["GATE_TOKENS_DIR"])),
        log=DownloadLog(Path(os.environ["GATE_LOG_FILE"])),
        upstream_host=os.environ["GATE_UPSTREAM_HOST"],
        upstream_port=int(os.environ["GATE_UPSTREAM_PORT"]),
    )
    server = create_server(config, ("0.0.0.0", int(os.environ["GATE_PORT"])))
    sys.stderr.write(f"maven gate ready, {len(entries)} allowed artifacts\n")
    server.serve_forever()


if __name__ == "__main__":
    main()
