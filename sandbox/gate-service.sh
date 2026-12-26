# Starts the Maven gate and its proxy for a script, as a Compose project of its own. To be sourced, not run.
# The volume with the downloaded files stays as a cache.
# Author: Ignacio Rodriguez Caro
# shellcheck shell=sh

: "${repo_root:?set it before sourcing this file}" "${MIGRA_COMPOSE_PROJECT:?set it before sourcing this file}"
: "${MIGRA_UID:?run through make}" "${MIGRA_GID:?run through make}"

# gate_compose <arguments...>: Docker Compose, for the services of this project only.
gate_compose() {
    docker compose -p "$MIGRA_COMPOSE_PROJECT" --project-directory "$repo_root" \
        --env-file "$repo_root/versions.env" --env-file "$repo_root/.env" "$@"
}

# start_gate: starts the gate and waits until it answers.
start_gate() { gate_compose up -d --wait --wait-timeout 180 maven-gate; }

# stop_gate: stops both services. It never fails.
stop_gate() { gate_compose down --timeout 2 >/dev/null 2>&1 || true; }
