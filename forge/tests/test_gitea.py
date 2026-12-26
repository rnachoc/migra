"""Tests of the client of Gitea, with the answers that the test plays.

Author: Ignacio Rodriguez Caro
"""

import unittest
from typing import Any

import gitea


class Played(gitea.Gitea):
    """A client that writes down its requests and answers from a table."""

    def __init__(self, answers: dict[str, Any]) -> None:
        """Take the answers by method and start of the path. An error in the table is raised."""
        super().__init__("http://localhost", "token")
        self.answers = answers
        self.requests: list[tuple[str, str, dict[str, Any] | None]] = []

    def call(self, method: str, path: str, body: dict[str, Any] | None = None) -> Any:
        """Answer the request."""
        self.requests.append((method, path, body))
        answer = next((it for start, it in self.answers.items() if f"{method} {path}".startswith(start)), None)
        if isinstance(answer, Exception):
            raise answer
        return answer


class GiteaTest(unittest.TestCase):
    """The rules that no reader can see in the interface."""

    def test_only_the_owner_merges_anywhere(self) -> None:
        """Both protections name the owner, also the one of the branches where Migra writes."""
        client = Played({"GET /user": {"login": "maintainer"}})

        client.protect("dev-0", "migra")

        rules = {body["rule_name"]: body for method, _, body in client.requests if method == "POST" and body}
        self.assertEqual(set(rules), {"main", "migra/**"})
        for rule in rules.values():
            self.assertTrue(rule["enable_merge_whitelist"])
            self.assertEqual(rule["merge_whitelist_usernames"], ["maintainer"])
            self.assertFalse(rule["enable_force_push"])
        self.assertEqual(rules["main"]["push_whitelist_usernames"], ["maintainer"])

    def test_finds_the_pull_request_that_is_there(self) -> None:
        """A second try opens nothing. The slashes of a branch are part of its name."""
        client = Played({"GET": {"number": 7}})

        number = client.open_pull_request("maintainer", "dev-0", "main", "migra/1/log4j-2", "t", "b", False)

        self.assertEqual(number, 7)
        self.assertEqual(client.requests, [("GET", "/repos/maintainer/dev-0/pulls/main/migra%2F1%2Flog4j-2", None)])

    def test_assigns_somebody_only_for_a_warning(self) -> None:
        """The owner reviews every pull request and is assigned to the ones with a warning."""
        for attention in (False, True):
            client = Played({"GET": gitea.ApiError("GET", "/", 404), "POST": {"number": 1}})

            client.open_pull_request("maintainer", "dev-0", "main", "b", "t", "text", attention)

            body = client.requests[-1][2] or {}
            self.assertEqual(body["reviewers"], ["maintainer"])
            self.assertEqual("assignees" in body, attention)

    def test_other_errors_are_errors(self) -> None:
        """Only 404 means that there is no pull request yet."""
        client = Played({"GET": gitea.ApiError("GET", "/x", 500)})

        with self.assertRaisesRegex(gitea.ApiError, "GET /x answered 500"):
            client.open_pull_request("maintainer", "dev-0", "main", "b", "t", "text", False)


if __name__ == "__main__":
    unittest.main()
