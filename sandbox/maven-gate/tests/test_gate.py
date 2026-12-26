"""Tests of the Maven gate: allowlist, step tokens, download log and the HTTP server against a fake upstream.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import contextlib
import hashlib
import http.client
import io
import json
import socket
import struct
import tempfile
import threading
import unittest
from collections.abc import Iterator
from concurrent.futures import ThreadPoolExecutor
from dataclasses import replace
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import gate

TOKEN = "a" * 32
OTHER_TOKEN = "b" * 32
POM = "commons-lang/commons-lang/2.6/commons-lang-2.6.pom"
JAR = "commons-lang/commons-lang/2.6/commons-lang-2.6.jar"
BIG_FILE = f"{JAR}.sha256"
# More than the socket buffers hold, so a client that leaves is noticed while the file is still being sent.
BIG_BODY = bytes(range(256)) * 65536


class AllowlistTest(unittest.TestCase):
    """Which paths an allowlist permits."""

    def setUp(self) -> None:
        """Create an allowlist with a few artifacts."""
        self.allowlist = gate.Allowlist.parse(
            [
                "# comment",
                "",
                "commons-lang:commons-lang:2.6",
                "javax.servlet:javax.servlet-api:3.1.0",
                "io.netty:netty-epoll:4.2.0.Final:linux-x86_64",
                "org.example:lib:1",
            ]
        )

    def test_permits_the_files_of_a_listed_version(self) -> None:
        """The pom, the jar and their checksums."""
        for suffix in ("pom", "jar", "pom.sha1", "jar.sha1", "jar.md5", "jar.sha256", "jar.sha512"):
            with self.subTest(suffix=suffix):
                found = self.allowlist.match(f"commons-lang/commons-lang/2.6/commons-lang-2.6.{suffix}")
                self.assertEqual("commons-lang:commons-lang:2.6", str(found))

    def test_permits_an_artifact_id_with_dots(self) -> None:
        """Dots are normal in an artifact id, but not in a directory of the group."""
        path = "javax/servlet/javax.servlet-api/3.1.0/javax.servlet-api-3.1.0.jar"
        self.assertEqual("javax.servlet:javax.servlet-api:3.1.0", str(self.allowlist.match(path)))

    def test_permits_the_list_of_classes_of_an_old_jdk(self) -> None:
        """Animal Sniffer downloads it as an artifact with a type of its own."""
        allowlist = gate.Allowlist.parse(["org.codehaus.mojo.signature:java16:1.1"])
        path = "org/codehaus/mojo/signature/java16/1.1/java16-1.1"
        self.assertIsNotNone(allowlist.match(f"{path}.signature"))
        self.assertIsNone(allowlist.match(f"{path}.zip"))

    def test_permits_only_the_listed_classifier(self) -> None:
        """Another classifier of the same version is another file."""
        base = "io/netty/netty-epoll/4.2.0.Final/netty-epoll-4.2.0.Final"
        self.assertIsNotNone(self.allowlist.match(f"{base}-linux-x86_64.jar"))
        self.assertIsNone(self.allowlist.match(f"{base}-osx-x86_64.jar"))

    def test_the_pom_of_an_artifact_with_a_classifier_is_permitted(self) -> None:
        """Maven reads the pom before the classified jar."""
        path = "io/netty/netty-epoll/4.2.0.Final/netty-epoll-4.2.0.Final.pom"
        self.assertIsNotNone(self.allowlist.match(path))

    def test_refuses_everything_else(self) -> None:
        """Other versions, other files and paths that only look like a listed one."""
        refused = {
            "another version": "commons-lang/commons-lang/2.5/commons-lang-2.5.pom",
            "a group with the same prefix": "commons-lang3/commons-lang/2.6/commons-lang-2.6.pom",
            "a classifier that could carry data out": "commons-lang/commons-lang/2.6/commons-lang-2.6-c2VjcmV0.jar",
            "a file name of another artifact": "commons-lang/commons-lang/2.6/evil-2.6.jar",
            "an unknown extension": "commons-lang/commons-lang/2.6/commons-lang-2.6.exe",
            "a group with a dot in a segment": "org.example/lib/1/lib-1.pom",
            "a version list": "commons-lang/commons-lang/maven-metadata.xml",
            "a directory": "commons-lang/commons-lang/2.6/",
            "too few segments": "commons-lang-2.6.jar",
            "an empty path": "",
        }
        for reason, path in refused.items():
            with self.subTest(reason):
                self.assertIsNone(self.allowlist.match(path))

    def test_the_version_list_has_only_allowed_versions(self) -> None:
        """Also those that are only listed with a classifier. The checksum belongs to the same content."""
        allowlist = gate.Allowlist.parse(["org.example.a:lib:1", "org.example.a:lib:1.5:tests", "org.example:lib:9"])
        content = allowlist.metadata("org/example/a/lib/maven-metadata.xml")
        self.assertEqual(
            b"<metadata><groupId>org.example.a</groupId><artifactId>lib</artifactId><versioning><versions>"
            b"<version>1</version><version>1.5</version></versions></versioning></metadata>\n",
            content,
        )
        checksum = allowlist.metadata("org/example/a/lib/maven-metadata.xml.sha1")
        self.assertEqual(hashlib.sha1(content).hexdigest().encode(), checksum)

    def test_there_is_no_version_list_for_anything_else(self) -> None:
        """Unknown artifacts, plugin groups, single versions and paths that only look like a listed one."""
        for path in (
            "org/example/other/maven-metadata.xml",
            "org/example/maven-metadata.xml",
            "org/example/lib/1/maven-metadata.xml",
            "org.example/lib/maven-metadata.xml",
            "org/example/lib/maven-metadata.xml.md5",
            "org/example/lib/maven-metadata-central.xml",
            "maven-metadata.xml",
        ):
            with self.subTest(path):
                self.assertIsNone(self.allowlist.metadata(path))

    def test_a_malformed_line_stops_the_start(self) -> None:
        """A wrong line is an error and is not skipped."""
        for line in ("commons-lang", "a:b", "a:b:c:d:e", "a:b:*", "a:b: 1", "../x:b:1"):
            with self.subTest(line), self.assertRaises(ValueError):
                gate.Allowlist.parse([line])


class StepTokensTest(unittest.TestCase):
    """How a token becomes the id of a step."""

    def setUp(self) -> None:
        """Create an empty directory of tokens."""
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.tokens = gate.StepTokens(self.root)

    def test_a_registered_token_names_its_step(self) -> None:
        """The content of the file is the step id."""
        (self.root / TOKEN).write_text("step-1\n", encoding="utf-8")
        self.assertEqual("step-1", self.tokens.step_of(TOKEN))

    def test_a_removed_token_stops_working(self) -> None:
        """The end of a run takes effect at once, without a cache."""
        (self.root / TOKEN).write_text("step-1\n", encoding="utf-8")
        (self.root / TOKEN).unlink()
        self.assertIsNone(self.tokens.step_of(TOKEN))

    def test_a_file_with_a_bad_step_id_is_refused(self) -> None:
        """Only a valid step id can get into the log."""
        (self.root / TOKEN).write_text("../../etc/passwd", encoding="utf-8")
        self.assertIsNone(self.tokens.step_of(TOKEN))

    def test_a_token_that_is_a_path_is_never_opened(self) -> None:
        """A token cannot point to another file."""
        (self.root / "short").write_text("step-1", encoding="utf-8")
        for token in ("short", "../" + TOKEN, "", "A" * 32, "a" * 31 + "/"):
            with self.subTest(token):
                self.assertIsNone(self.tokens.step_of(token))


class _Upstream(BaseHTTPRequestHandler):
    """Fake Reposilite. Records what it was asked and answers from a fixed table."""

    requested: list[str]

    def do_GET(self) -> None:
        """Record the path and give the answer of the table."""
        self.requested.append(self.path)
        if self.path == f"/releases/{POM}":
            body = b"<project/>"
            self.send_response(200)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        elif self.path == f"/releases/{BIG_FILE}":
            self.send_response(200)
            self.send_header("Content-Length", str(len(BIG_BODY)))
            self.end_headers()
            with contextlib.suppress(ConnectionError):
                self.wfile.write(BIG_BODY)
        elif self.path == f"/releases/{JAR}":
            self.send_response(302)
            self.send_header("Location", "http://169.254.169.254/latest/meta-data")
            self.send_header("Content-Length", "0")
            self.end_headers()
        elif self.path == f"/releases/{JAR}.sha1":
            # Promises more bytes than it sends, like a connection cut half way.
            self.send_response(200)
            self.send_header("Content-Length", "40")
            self.end_headers()
            self.wfile.write(b"abc")
            self.close_connection = True
        else:
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()

    def log_message(self, format: str, *args: object) -> None:
        """Keep the output of the tests clean."""


@contextlib.contextmanager
def _serving(server: ThreadingHTTPServer) -> Iterator[int]:
    """Run a server in a thread and give its port. It is stopped at the end."""
    thread = threading.Thread(target=server.serve_forever, kwargs={"poll_interval": 0.02}, daemon=True)
    thread.start()
    try:
        yield server.server_address[1]
    finally:
        server.shutdown()
        server.server_close()


class GateServerTest(unittest.TestCase):
    """The whole gate over HTTP, in front of the fake upstream."""

    def setUp(self) -> None:
        """Start an upstream and a gate, with one allowed artifact and one token."""
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        root = Path(directory.name)
        (root / "tokens").mkdir()
        (root / "tokens" / TOKEN).write_text("step-1", encoding="utf-8")
        self.log_file = root / "downloads.jsonl"
        self.root = root

        self.requested: list[str] = []
        handler = type("Upstream", (_Upstream,), {"requested": self.requested})
        upstream_port = self.enterContext(_serving(ThreadingHTTPServer(("127.0.0.1", 0), handler)))
        self.config = gate.GateConfig(
            allowlist=gate.Allowlist.parse(["commons-lang:commons-lang:2.6"]),
            tokens=gate.StepTokens(root / "tokens"),
            log=gate.DownloadLog(self.log_file),
            upstream_host="127.0.0.1",
            upstream_port=upstream_port,
            max_requests_per_key=8,
        )
        self.start(self.config)

    def start(self, config: gate.GateConfig) -> None:
        """Start a gate with this configuration, which replaces the one of `setUp`."""
        self.port = self.enterContext(_serving(gate.create_server(config, ("127.0.0.1", 0))))

    def request(self, path: str, method: str = "GET") -> tuple[int, bytes]:
        """Send one request to the gate and return the status and the body."""
        connection = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        self.addCleanup(connection.close)
        connection.request(method, path)
        response = connection.getresponse()
        return response.status, response.read()

    def events(self) -> list[dict[str, object]]:
        """Return the lines of the download log."""
        if not self.log_file.exists():
            return []
        return [json.loads(line) for line in self.log_file.read_text(encoding="utf-8").splitlines()]

    def test_serves_an_allowed_file_and_logs_step_coordinates_and_time(self) -> None:
        """The normal case, with every field of its line."""
        status, body = self.request(f"/{TOKEN}/{POM}")

        self.assertEqual((200, b"<project/>"), (status, body))
        event = self.wait_for_event()
        self.assertEqual("step-1", event["step"])
        self.assertEqual("commons-lang:commons-lang:2.6", event["coordinates"])
        self.assertEqual("commons-lang-2.6.pom", event["file"])
        self.assertEqual("allowed", event["decision"])
        self.assertEqual(200, event["status"])
        self.assertEqual(len(body), event["bytes"])
        self.assertRegex(str(event["time"]), r"^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z$")

    def test_head_returns_the_length_and_no_body(self) -> None:
        """HEAD tells the size and sends no file."""
        # Over a plain socket, because http.client hides a body that should not be there.
        headers, _, body = self.raw_answer(f"HEAD /{TOKEN}/{POM} HTTP/1.1").partition(b"\r\n\r\n")
        self.assertIn(b"Content-Length: 10", headers)
        self.assertEqual(b"", body)

    def test_a_large_file_arrives_whole(self) -> None:
        """A file that needs many chunks."""
        self.assertEqual((200, BIG_BODY), self.request(f"/{TOKEN}/{BIG_FILE}"))

    def test_one_connection_serves_several_requests(self) -> None:
        """Maven keeps its connections open, also after a refusal."""
        connection = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        self.addCleanup(connection.close)
        connection.connect()
        first_socket = connection.sock
        found = []
        for method, path in (
            ("GET", f"/{TOKEN}/{POM}"),
            ("GET", f"/{TOKEN}/junit/junit/4.13.2/junit-4.13.2.pom"),
            ("HEAD", f"/{TOKEN}/{POM}"),
            ("GET", f"/{TOKEN}/{POM}.md5"),
            ("GET", f"/{TOKEN}/{POM}"),
        ):
            connection.request(method, path)
            response = connection.getresponse()
            found.append((response.status, response.read()))
        self.assertIs(first_socket, connection.sock)
        self.assertEqual([(200, b"<project/>"), (403, b""), (200, b""), (404, b""), (200, b"<project/>")], found)

    def test_an_artifact_outside_the_allowlist_never_reaches_the_upstream(self) -> None:
        """It is refused and logged as denied."""
        status, _ = self.request(f"/{TOKEN}/junit/junit/4.13.2/junit-4.13.2.pom")

        self.assertEqual(403, status)
        self.assertEqual([], self.requested)
        event = self.wait_for_event()
        self.assertEqual("denied", event["decision"])
        self.assertEqual("junit/junit/4.13.2/junit-4.13.2.pom", event["path"])

    def test_a_version_list_comes_from_the_gate_and_is_logged(self) -> None:
        """The upstream would answer with every version there is."""
        path = "commons-lang/commons-lang/maven-metadata.xml"
        status, body = self.request(f"/{TOKEN}/{path}")

        self.assertEqual(200, status)
        self.assertIn(b"<version>2.6</version>", body)
        self.assertEqual((200, b""), self.request(f"/{TOKEN}/{path}", "HEAD"))
        self.assertEqual([], self.requested)
        event = self.wait_for_event()
        self.assertEqual(("step-1", "versions", path), (event["step"], event["decision"], event["path"]))

    def test_an_unknown_token_is_refused_and_logged_without_the_token(self) -> None:
        """The log must never hold a token."""
        self.assertEqual(403, self.request(f"/{OTHER_TOKEN}/{POM}")[0])

        self.assertEqual("unknown-token", self.wait_for_event()["decision"])
        self.assertEqual([], self.requested)
        self.assertNotIn(OTHER_TOKEN, self.log_file.read_text(encoding="utf-8"))

    def test_a_long_path_is_cut_in_the_log(self) -> None:
        """A client cannot fill the log with one request."""
        self.assertEqual(403, self.request(f"/{TOKEN}/{'a' * 5000}")[0])
        self.assertEqual("a" * 512, self.wait_for_event()["path"])

    def test_paths_that_leave_the_repository_are_refused(self) -> None:
        """Dots, encoded dots, double slashes, queries and the like."""
        for path in (
            f"/{TOKEN}/../api/tokens",
            f"/{TOKEN}/%2e%2e/api/tokens",
            f"/{TOKEN}/{POM}?x=1",
            f"/{TOKEN}//{POM}",
            f"/{TOKEN}/{POM}%0d%0aX:1",
            "/api/maven/details",
            "/openapi",
            f"http://postgres:5432/{POM}",
        ):
            with self.subTest(path):
                self.assertEqual(403, self.raw(f"GET {path} HTTP/1.1"))
        self.assertEqual([], self.requested)
        # Logged, but without the path: it can hold a token.
        events = self.wait_for_events(8)
        self.assertEqual({("malformed", 403)}, {(event["decision"], event["status"]) for event in events})
        self.assertNotIn(TOKEN, self.log_file.read_text(encoding="utf-8"))

    def test_it_is_not_a_forward_proxy(self) -> None:
        """Absolute URLs and CONNECT do not lead to other hosts."""
        self.assertEqual(501, self.raw("CONNECT postgres:5432 HTTP/1.1"))
        event = self.wait_for_event()
        self.assertEqual(("malformed", 501), (event["decision"], event["status"]))

    def test_malformed_requests_have_a_budget(self) -> None:
        """They have no token, so they count for the address of the client."""
        statuses = [self.request("/openapi")[0] for _ in range(10)]
        self.assertEqual([403] * 8 + [429] * 2, statuses)
        self.assertEqual(9, len(self.wait_for_events(9)))

    def test_a_request_with_a_body_is_refused(self) -> None:
        """Its body would be read as the next request."""
        for header in ("Content-Length: 20", "Transfer-Encoding: chunked"):
            with self.subTest(header):
                self.assertEqual(400, self.raw(f"GET /{TOKEN}/{POM} HTTP/1.1\r\n{header}"))
        self.assertEqual([], self.requested)

    def test_uploads_are_refused(self) -> None:
        """The gate only gives files."""
        self.assertEqual(501, self.raw(f"PUT /{TOKEN}/{POM} HTTP/1.1"))

    def test_a_redirect_from_the_upstream_is_not_followed(self) -> None:
        """The upstream cannot send the gate to another host."""
        self.assertEqual(502, self.request(f"/{TOKEN}/{JAR}")[0])

    def test_a_missing_file_stays_a_404(self) -> None:
        """Maven needs to see that a file does not exist."""
        self.assertEqual(404, self.request(f"/{TOKEN}/{POM}.md5")[0])

    def test_a_cut_download_is_not_reported_as_complete(self) -> None:
        """The client and the log both see that it is incomplete."""
        with self.assertRaises(http.client.IncompleteRead):
            self.request(f"/{TOKEN}/{JAR}.sha1")
        self.assertEqual("incomplete", self.wait_for_events(2)[1]["decision"])

    def test_a_client_that_leaves_is_not_an_upstream_error(self) -> None:
        """The log says incomplete, and does not blame the upstream."""
        with socket.create_connection(("127.0.0.1", self.port), timeout=5) as connection:
            connection.sendall(f"GET /{TOKEN}/{BIG_FILE} HTTP/1.1\r\n\r\n".encode())
            connection.recv(100)
            # Closes with a reset.
            connection.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
        allowed, incomplete = self.wait_for_events(2)
        self.assertEqual(("allowed", len(BIG_BODY)), (allowed["decision"], allowed["bytes"]))
        self.assertEqual("incomplete", incomplete["decision"])
        self.assertLess(incomplete["bytes"], len(BIG_BODY))

    def test_an_upstream_that_is_down_is_a_502(self) -> None:
        """It is logged as an error of the upstream."""
        with socket.socket() as unused:
            unused.bind(("127.0.0.1", 0))
            self.start(replace(self.config, upstream_port=unused.getsockname()[1]))
            self.assertEqual(502, self.request(f"/{TOKEN}/{POM}")[0])
        self.assertEqual("upstream-error", self.wait_for_event()["decision"])

    def test_nothing_is_served_when_it_cannot_be_logged(self) -> None:
        """No log, no file."""
        self.start(replace(self.config, log=gate.DownloadLog(self.root)))
        with contextlib.redirect_stderr(io.StringIO()):
            for path in (f"/{TOKEN}/{POM}", f"/{TOKEN}/junit/junit/4.13.2/junit-4.13.2.pom", "/openapi", "/healthz"):
                with self.subTest(path):
                    self.assertEqual((503, b""), self.request(path))

    def test_one_client_cannot_take_every_connection(self) -> None:
        """Connections over the limit are closed, and closing one makes room."""
        idle = [socket.create_connection(("127.0.0.1", self.port)) for _ in range(gate.MAX_CONNECTIONS_PER_CLIENT)]
        with socket.create_connection(("127.0.0.1", self.port), timeout=5) as refused:
            self.assertEqual(b"", refused.recv(1))
        for connection in idle:
            connection.close()
        for _ in range(100):
            with contextlib.suppress(OSError, http.client.HTTPException):
                self.assertEqual(200, self.request("/healthz")[0])
                return
            threading.Event().wait(0.02)
        self.fail("closed connections were never given back")

    def test_a_token_has_a_request_budget(self) -> None:
        """Over the budget, only the first refusal is logged."""
        statuses = [self.request(f"/{TOKEN}/{POM}")[0] for _ in range(10)]
        self.assertEqual([200] * 8 + [429] * 2, statuses)
        # The refusal is logged once, so a loop cannot fill the disk through the log.
        self.assertEqual(9, len(self.wait_for_events(9)))

    def test_the_budget_holds_with_concurrent_requests(self) -> None:
        """Requests at the same time do not get past the limit."""
        with ThreadPoolExecutor(20) as pool:
            statuses = list(pool.map(lambda _: self.request(f"/{TOKEN}/{POM}")[0], range(20)))
        self.assertEqual([200] * 8 + [429] * 12, sorted(statuses))

    def test_unknown_tokens_share_one_budget(self) -> None:
        """A new token for each request gives no new budget."""
        statuses = [self.request(f"/{index:032x}/{POM}")[0] for index in range(10)]
        self.assertEqual([403] * 8 + [429] * 2, statuses)
        self.assertEqual(9, len(self.wait_for_events(9)))

    def test_health_check_needs_no_token(self) -> None:
        """Docker asks for it from inside the container."""
        self.assertEqual(200, self.request("/healthz")[0])
        self.assertEqual([], self.events())

    def raw(self, request_line: str) -> int:
        """Send a request line as it is and return the status."""
        return int(self.raw_answer(request_line).split()[1])

    def raw_answer(self, request_line: str) -> bytes:
        """Send a request line as it is and return the whole answer."""
        with socket.create_connection(("127.0.0.1", self.port), timeout=5) as connection:
            connection.sendall(f"{request_line}\r\nHost: gate\r\nConnection: close\r\n\r\n".encode())
            return connection.makefile("rb").read()

    def wait_for_event(self) -> dict[str, object]:
        """Return the last line of the log, once there is one."""
        return self.wait_for_events(1)[-1]

    def wait_for_events(self, count: int) -> list[dict[str, object]]:
        """The gate logs after it answers, so the client can be faster than the log."""
        for _ in range(100):
            if len(events := self.events()) >= count:
                return events
            threading.Event().wait(0.02)
        self.fail(f"fewer than {count} events were logged")


if __name__ == "__main__":
    unittest.main()
