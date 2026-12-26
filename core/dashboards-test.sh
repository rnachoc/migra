#!/usr/bin/env sh
# Starts Grafana on a database with one run and asks for every panel. Then it checks that the account of the dashboards
# reaches nothing else.
# Author: Ignacio Rodriguez Caro
# Usage: core/dashboards-test.sh   (through make test-dashboards)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
# shellcheck source=core/lib/services.sh
. "$repo_root/core/lib/services.sh"
# shellcheck source=core/lib/dashboards.sh
. "$repo_root/core/lib/dashboards.sh"
name=migra-dashboards-test-$$
# Runs at every end: removes the containers.
cleanup() {
    stop_dashboards "$name"
    stop_services "$name"
}
trap cleanup EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# owner: reads SQL and runs it as core does.
owner() { docker exec -i "$name-postgres" psql -U migra -d migra -qX -v ON_ERROR_STOP=1; }

docker network create --internal "$name" >/dev/null
docker run -d --name "$name-postgres" --network "$name" --network-alias postgres --tmpfs /var/lib/postgresql \
    -e POSTGRES_USER=migra -e POSTGRES_PASSWORD="$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')" -e POSTGRES_DB=migra \
    "$POSTGRES_IMAGE" >/dev/null
wait_for "$name-postgres" pg_isready -q -h 127.0.0.1 -U migra -d migra
for migration in "$repo_root"/core/src/main/resources/db/migration/V[0-9]*.sql; do owner <"$migration"; done
owner <"$repo_root/core/dashboards/test-run.sql"
start_dashboards "$name"
docker run --rm --network "$name" --read-only --cap-drop ALL --user "$(id -u):$(id -g)" \
    -v "$repo_root/core/dashboards:/dashboards:ro" "$PYTHON_IMAGE" python -I -B /dashboards/check.py \
    "http://$name-grafana:3000"
