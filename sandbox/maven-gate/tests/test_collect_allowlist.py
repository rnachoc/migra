"""Tests of the script that turns the Maven repository of a trusted build into allowlist entries."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import collect_allowlist
import gate


class CollectAllowlistTest(unittest.TestCase):
    def setUp(self) -> None:
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.repository = Path(directory.name)

    def add(self, *paths: str) -> None:
        for path in paths:
            file = self.repository / path
            file.parent.mkdir(parents=True, exist_ok=True)
            file.touch()

    def test_lists_each_version_once_and_sorted(self) -> None:
        self.add(
            "org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.pom",
            "org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar",
            "org/slf4j/slf4j-api/2.0.20/_remote.repositories",
            "commons-lang/commons-lang/2.6/commons-lang-2.6.pom",
        )
        self.assertEqual(
            ["commons-lang:commons-lang:2.6", "org.slf4j:slf4j-api:2.0.20"],
            collect_allowlist.collect([self.repository]),
        )

    def test_keeps_the_classifier(self) -> None:
        self.add(
            "io/netty/epoll/4.2.0.Final/epoll-4.2.0.Final.pom",
            "io/netty/epoll/4.2.0.Final/epoll-4.2.0.Final-linux-x86_64.jar",
        )
        self.assertEqual(
            ["io.netty:epoll:4.2.0.Final", "io.netty:epoll:4.2.0.Final:linux-x86_64"],
            collect_allowlist.collect([self.repository]),
        )

    def test_leaves_out_artifacts_the_build_installed_itself(self) -> None:
        self.add("com/brisa/pedidos/brisa-web/3.4.0-SNAPSHOT/brisa-web-3.4.0-SNAPSHOT.jar")
        self.assertEqual([], collect_allowlist.collect([self.repository]))

    def test_every_collected_line_is_accepted_by_the_gate(self) -> None:
        path = "javax/servlet/javax.servlet-api/3.1.0/javax.servlet-api-3.1.0.jar"
        self.add(path)
        lines = collect_allowlist.collect([self.repository])
        self.assertIsNotNone(gate.Allowlist.parse(lines).match(path))


if __name__ == "__main__":
    unittest.main()
