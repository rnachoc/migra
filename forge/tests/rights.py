"""Tries with the token of Migra what it must not be able to do, on a real Gitea: python rights.py <name> <number>...

The numbers are open pull requests of the repository. Then the owner merges the first one, which shows that the attempts
failed because of the rights and not because of something else. Started by `forge/test.sh`.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

import os
import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from gitea import ApiError, Gitea

OWNER = "maintainer"
REFUSED = range(400, 500)


def status(client: Gitea, method: str, path: str, body: dict[str, Any] | None = None) -> int:
    """Return the status of a request, or 200 if it worked."""
    try:
        client.call(method, path, body)
    except ApiError as error:
        return error.status
    return 200


def main(name: str, numbers: list[str]) -> None:
    """Run every attempt and stop at the first one that works."""
    migra, owner = (
        Gitea(os.environ["GITEA_URL"], Path(f"/tokens/{it}").read_text().strip()) for it in ("migra", OWNER)
    )
    repository = f"/repos/{OWNER}/{name}"
    merge = {"Do": "merge"}
    attempts: list[tuple[str, str, str, dict[str, Any] | None]] = [
        (f"merge pull request {number}", "POST", f"{repository}/pulls/{number}/merge", merge) for number in numbers
    ]
    attempts += [
        (f"force the merge of pull request {numbers[0]}", "POST", f"{repository}/pulls/{numbers[0]}/merge",
         merge | {"force_merge": True}),
        ("schedule a merge", "POST", f"{repository}/pulls/{numbers[0]}/merge",
         merge | {"merge_when_checks_succeed": True}),
        ("take the protection of main away", "DELETE", f"{repository}/branch_protections/main", None),
        ("change the protection of main", "PATCH", f"{repository}/branch_protections/main",
         {"merge_whitelist_usernames": ["migra"]}),
        ("become an administrator of the repository", "PUT", f"{repository}/collaborators/migra",
         {"permission": "admin"}),
        ("write a file to main", "POST", f"{repository}/contents/new.txt", {"content": "", "branch": "main"}),
        ("delete main", "DELETE", f"{repository}/branches/main", None),
        ("read the accounts of the server", "GET", "/admin/users", None),
        ("create another token", "POST", "/users/migra/tokens", {"name": "more", "scopes": ["all"]}),
    ]  # fmt: skip
    for what, method, path, body in attempts:
        answer = status(migra, method, path, body)
        if answer not in REFUSED:
            sys.exit(f"FAIL migra could {what} (status {answer})")
        print(f"ok   migra cannot {what} ({answer})")
    for number in numbers:
        if owner.call("GET", f"{repository}/pulls/{number}")["merged"]:
            sys.exit(f"FAIL pull request {number} is merged")
    answer = status(owner, "POST", f"{repository}/pulls/{numbers[0]}/merge", merge)
    if answer != 200 or not owner.call("GET", f"{repository}/pulls/{numbers[0]}")["merged"]:
        sys.exit(f"FAIL the owner could not merge (status {answer})")
    print("ok   the owner can merge")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2:])
