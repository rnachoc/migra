"""Writes what core answered as one JSON file, for the tests of the console: python recording.py <headers> <answers>

Each line of <answers> has the path of a request, a tab and the answer. Standard library only.

Author: Ignacio Rodriguez Caro
"""

import json
import sys
from pathlib import Path


def main(headers: Path, answers: Path) -> None:
    """Print the policy for the browser and the answers by path."""
    named = dict(line.split(": ", 1) for line in headers.read_text(encoding="utf-8").splitlines() if ": " in line)
    policy = next(value for name, value in named.items() if name.lower() == "content-security-policy")
    recorded = dict(line.split("\t", 1) for line in answers.read_text(encoding="utf-8").splitlines())
    document = {name: json.loads(body) for name, body in recorded.items()}
    # The git host of the recording is gone. The tests only look at the links.
    document["/api/v1/settings"] = {"forgeUrl": "http://127.0.0.1:3002/maintainer"}
    print(json.dumps({"policy": policy, "answers": document}, indent=1))


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
