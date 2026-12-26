#!/usr/bin/env sh
# The end-to-end demo without a key: the run of core/run-test.sh, whose git host stays for somebody to look at.
# Author: Ignacio Rodriguez Caro
# Usage: core/demo.sh <target>   (through make demo)
#        core/demo.sh stop       removes the git host of the demo   (through make demo-stop)
#   FORGE_PORT is the port of the git host on this machine, 3002 by default.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
target=${1:?usage: core/demo.sh <target> | stop}
FORGE_PORT=${FORGE_PORT:-3002}
export FORGE_PORT
MIGRA_COMPOSE_PROJECT=migra-run-test
if [ "$target" = stop ]; then
    # shellcheck source=forge/lib/forge.sh
    . "$repo_root/forge/lib/forge.sh"
    stop_forge
    exit 0
fi
sh "$repo_root/core/run-test.sh" "$target"
echo
echo "Two steps passed the gate. Their pull requests wait for you at http://127.0.0.1:$FORGE_PORT/maintainer/$target/pulls"
echo "Sign in as maintainer. The password is in .data/forge/$MIGRA_COMPOSE_PROJECT/maintainer.password"
echo "Each one has its evidence. Only you can merge them: the account of Migra has no right to do it."
echo "make demo-stop removes everything."
