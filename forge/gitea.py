"""Talks to the API of Gitea with the token of one account. Standard library only.

    gitea.py repository <name> <migra>       creates a private repository where the account <migra> can write
    gitea.py protect <name> <migra>          lets only the owner merge, and nobody but <migra> push to its branches
    gitea.py open <owner> <name> <base> <branch> <title> <body-file> [--attention]   prints the number
    gitea.py list <owner> <name>             prints every pull request: number, branch>branch it goes into, warnings

The address comes from GITEA_URL and the token from the file /token.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

BRANCHES_OF_MIGRA = "migra/**"
TIMEOUT_SECONDS = 60


class ApiError(Exception):
    """Gitea refused a request. The message has no token and no content."""

    def __init__(self, method: str, path: str, status: int) -> None:
        """Keep the status for callers that expect it."""
        super().__init__(f"{method} {path} answered {status}")
        self.status = status


class Gitea:
    """A client with the rights of one account."""

    def __init__(self, url: str, token: str) -> None:
        """Keep the address and the token."""
        self._url = url.rstrip("/") + "/api/v1"
        self._token = token

    def call(self, method: str, path: str, body: dict[str, Any] | None = None) -> Any:
        """Send a request and return the JSON of the answer, or None if it is empty."""
        request = urllib.request.Request(
            self._url + path,
            method=method,
            data=None if body is None else json.dumps(body).encode(),
            headers={"Authorization": f"token {self._token}", "Content-Type": "application/json"},
        )
        try:
            with urllib.request.urlopen(request, timeout=TIMEOUT_SECONDS) as answer:
                content = answer.read()
        except urllib.error.HTTPError as error:
            raise ApiError(method, path, error.code) from None
        return json.loads(content) if content else None

    def create_repository(self, name: str, migra: str) -> None:
        """Create a repository of the owner of the token. Writing is what a pull request needs, and not more."""
        owner = self.call("POST", "/user/repos", {"name": name, "private": True, "default_branch": "main"})["owner"]
        self.call("PUT", f"/repos/{owner['login']}/{name}/collaborators/{migra}", {"permission": "write"})

    def protect(self, name: str, migra: str) -> None:
        """Protect main, and also the branches of Migra: a pull request can go into the branch of the step before."""
        owner = self.call("GET", "/user")["login"]
        for rule, pusher in (("main", owner), (BRANCHES_OF_MIGRA, migra)):
            self.call(
                "POST",
                f"/repos/{owner}/{name}/branch_protections",
                {
                    "rule_name": rule,
                    "enable_push": True,
                    "enable_push_whitelist": True,
                    "push_whitelist_usernames": [pusher],
                    "enable_merge_whitelist": True,
                    "merge_whitelist_usernames": [owner],
                    "enable_force_push": False,
                    "block_on_rejected_reviews": True,
                },
            )

    def open_pull_request(
        self, owner: str, name: str, base: str, branch: str, title: str, body: str, attention: bool
    ) -> int:
        """Open a pull request, or return the one that this branch has already."""
        quoted = "/".join(urllib.parse.quote(it, safe="") for it in (base, branch))
        try:
            return int(self.call("GET", f"/repos/{owner}/{name}/pulls/{quoted}")["number"])
        except ApiError as error:
            if error.status != 404:
                raise
        request = {"base": base, "head": branch, "title": title, "body": body, "reviewers": [owner]}
        if attention:
            request["assignees"] = [owner]
        return int(self.call("POST", f"/repos/{owner}/{name}/pulls", request)["number"])

    def list_pull_requests(self, owner: str, name: str) -> list[str]:
        """Describe the pull requests, the first one first. The ones with warnings have somebody assigned."""
        found = self.call("GET", f"/repos/{owner}/{name}/pulls?state=all&limit=50")
        return [
            f"{it['number']} {it['head']['label']}>{it['base']['label']}{' attention' if it['assignees'] else ''}"
            for it in sorted(found, key=lambda it: it["number"])
        ]


def main(arguments: list[str]) -> None:
    """Run one command."""
    gitea = Gitea(os.environ["GITEA_URL"], Path("/token").read_text(encoding="utf-8").strip())
    match arguments:
        case ["repository", name, migra]:
            gitea.create_repository(name, migra)
        case ["protect", name, migra]:
            gitea.protect(name, migra)
        case ["open", owner, name, base, branch, title, body, *rest] if rest in ([], ["--attention"]):
            text = Path(body).read_text(encoding="utf-8")
            print(gitea.open_pull_request(owner, name, base, branch, title, text, bool(rest)))
        case ["list", owner, name]:
            print(*gitea.list_pull_requests(owner, name), sep="\n")
        case _:
            sys.exit(__doc__)


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except ApiError as error:
        sys.exit(f"gitea: {error}")
