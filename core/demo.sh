#!/usr/bin/env sh
# The end-to-end demo without a key: the run of core/run-test.sh, whose console and git host stay for somebody to look at.
# Author: Ignacio Rodriguez Caro
# Usage: core/demo.sh <target>   (through make demo)
#        core/demo.sh dashboards adds Grafana to a demo that is running   (through make dashboards)
#        core/demo.sh stop       removes what the demo left running   (through make demo-stop)
#   CONSOLE_PORT, FORGE_PORT and GRAFANA_PORT are the ports on this machine, 3003, 3002 and 3004 by default.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
target=${1:?usage: core/demo.sh <target> | dashboards | stop}
FORGE_PORT=${FORGE_PORT:-3002} CONSOLE_PORT=${CONSOLE_PORT:-3003} MIGRA_RUN_NAME=migra-demo
export FORGE_PORT CONSOLE_PORT MIGRA_RUN_NAME
MIGRA_COMPOSE_PROJECT=migra-run-test
# shellcheck source=core/lib/run.sh
. "$repo_root/core/lib/run.sh"
# shellcheck source=core/lib/dashboards.sh
. "$repo_root/core/lib/dashboards.sh"
stop_dashboards "$MIGRA_RUN_NAME"
if [ "$target" = dashboards ]; then
    GRAFANA_PORT=${GRAFANA_PORT:-3004}
    [ -n "$(docker ps -q -f "name=^$MIGRA_RUN_NAME-postgres$")" ] || { echo "run make demo first" >&2; exit 65; }
    start_dashboards "$MIGRA_RUN_NAME" -p "127.0.0.1:$GRAFANA_PORT:3000"
    echo "The dashboard is at http://127.0.0.1:$GRAFANA_PORT/d/migra"
    exit 0
fi
stop_core "$MIGRA_RUN_NAME"
stop_forge
[ "$target" != stop ] || exit 0
sh "$repo_root/core/run-test.sh" "$target"
echo
echo "Two steps passed the gate. Their pull requests wait for you at http://127.0.0.1:$FORGE_PORT/maintainer/$target/pulls"
echo "Sign in as maintainer. The password is in .data/forge/$MIGRA_COMPOSE_PROJECT/maintainer.password"
echo "Each one has its evidence. Only you can merge them: the account of Migra has no right to do it."
echo "make dashboards adds Grafana, and mcp/README.md says how to ask Claude about this run."
echo "make demo-stop removes everything that is running."
