"""Starts the server on the standard input and output.

MIGRA_URL is the address of core, and MIGRA_API_KEY_FILE a file with the key of a viewer. A file, because the
configuration of a client of MCP is often shared.

Author: Ignacio Rodriguez Caro
"""

import os
import sys
from pathlib import Path

from migra_mcp.core_client import CoreClient
from migra_mcp.server import create_server


def main() -> None:
    """Read the settings and serve until the client goes away."""
    try:
        key = Path(os.environ["MIGRA_API_KEY_FILE"]).read_text(encoding="utf-8").strip()
        client = CoreClient(os.environ["MIGRA_URL"], key)
    except KeyError as missing:
        sys.exit(f"migra-mcp: {missing.args[0]} is not set")
    except (OSError, ValueError) as error:
        sys.exit(f"migra-mcp: {error}")
    create_server(client).run()


if __name__ == "__main__":
    main()
