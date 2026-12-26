# Starts core as a user would, lets it work on one plan and tells how the steps ended. To be sourced, not run.
# The script that sources it sets repo_root and MIGRA_COMPOSE_PROJECT, and calls end_run in its cleanup.
# Author: Ignacio Rodriguez Caro
# shellcheck shell=sh

: "${repo_root:?set it before sourcing this file}"
# shellcheck source=sandbox/gate-service.sh
. "$repo_root/sandbox/gate-service.sh"
# shellcheck source=core/lib/services.sh
. "$repo_root/core/lib/services.sh"
# shellcheck source=forge/lib/forge.sh
. "$repo_root/forge/lib/forge.sh"
run_runner='' run='' run_name='' run_tmp=''

# start_run <target> <plan.json>: starts the services, the git host, core and the step runner, and asks for a run. The
# safety net of the application has to be there (verifier/record-net.sh). Sets run.
# With CONSOLE_PORT the console is on that port of this machine, and end_run leaves it there. MIGRA_RUN_NAME is the name
# of the containers, for somebody who has to find them later.
start_run() {
    run_target=$1 run_plan=$2
    run_jar=$repo_root/core/target/migra-core-0.0.1-SNAPSHOT.jar
    [ -f "$run_jar" ] || { echo "core is not built (run make test-core)" >&2; return 65; }
    run_name=${MIGRA_RUN_NAME:-$MIGRA_COMPOSE_PROJECT-$$}
    run_console=$repo_root/console/dist/console/browser
    [ -f "$run_console/index.html" ] || { echo "the console is not built (run make console)" >&2; return 65; }
    mkdir -p "$repo_root/.data/run-test"
    run_tmp=$(mktemp -d "$repo_root/.data/run-test/XXXXXX")
    mkdir -p "$run_tmp/plans/$run_target" "$run_tmp/jobs"
    cp "$run_plan" "$run_tmp/plans/$run_target/plan.json"
    sh "$repo_root/scripts/new-api-key.sh" test-operator OPERATOR >"$run_tmp/key"
    run_key=$(sed -n 's/^key, for the caller: *//p' "$run_tmp/key")
    run_entry=$(sed -n 's/^entry, for MIGRA_API_KEYS: *//p' "$run_tmp/key")
    # The key of the MCP server, alone in its file. It can only read.
    sh "$repo_root/scripts/new-api-key.sh" mcp VIEWER >"$run_tmp/viewer"
    (umask 077 && sed -n 's/^key, for the caller: *//p' "$run_tmp/viewer" >"$run_tmp/viewer.key")
    run_entry=$run_entry,$(sed -n 's/^entry, for MIGRA_API_KEYS: *//p' "$run_tmp/viewer")

    start_gate >"$run_tmp/up.log" 2>&1 || { cat "$run_tmp/up.log" >&2; return 1; }
    start_services "$run_name"
    stop_forge
    start_forge
    forge_accounts
    forge_repository "$run_target" >"$run_tmp/forge.log" 2>&1 || { cat "$run_tmp/forge.log" >&2; return 1; }
    # Inside the container core listens on the network of the run. Outside it, only this machine reaches the port.
    set -- -e MIGRA_ADDRESS=0.0.0.0
    [ -z "${CONSOLE_PORT:-}" ] || set -- "$@" -p "127.0.0.1:$CONSOLE_PORT:8080"
    [ -z "${FORGE_PORT:-}" ] || set -- "$@" -e "MIGRA_FORGE_URL=http://127.0.0.1:$FORGE_PORT/maintainer"
    # shellcheck disable=SC2086
    docker run -d --name "$run_name-core" --network "$run_name" --user "$(id -u):$(id -g)" --read-only --tmpfs /tmp \
        --cap-drop ALL --security-opt no-new-privileges --memory 1g $core_env -e MIGRA_API_KEYS="$run_entry" \
        -e MIGRA_TARGETS_DIR=/plans -e MIGRA_JOBS_DIR=/jobs -v "$run_jar:/core.jar:ro" \
        -e MIGRA_CONSOLE_DIR=/console -v "$run_console:/console:ro" "$@" \
        -v "$run_tmp/plans:/plans:ro" -v "$run_tmp/jobs:/jobs" --entrypoint '' "$MAVEN_JDK25_IMAGE" \
        java -jar /core.jar >/dev/null
    sh "$repo_root/core/step-runner.sh" "$run_tmp/jobs" >"$run_tmp/runner.log" 2>&1 &
    run_runner=$!
    wait_for "$run_name-core" curl -fsS http://localhost:8080/actuator/health
    run_api -H 'Content-Type: application/json' -d "{\"target\":\"$run_target\"}" http://localhost:8080/api/v1/runs \
        >"$run_tmp/run" || true
    run=$(sed -n 's/.*"id":"\([0-9a-f-]*\)".*/\1/p' "$run_tmp/run")
    [ -n "$run" ] || { echo "the run did not start: $(cat "$run_tmp/run")" >&2; run_logs; return 1; }
}

# run_api <curl arguments...>: calls core with the key of the operator and prints the answer.
run_api() {
    docker exec "$run_name-core" curl -sS -m 20 -H "X-Api-Key: $run_key" "$@" 2>"$run_tmp/curl.log"
}

# wait_run <seconds>: waits until the run has ended.
wait_run() {
    run_waited=0
    until run_api "http://localhost:8080/api/v1/runs/$run" | grep -q '"status":"FINISHED"'; do
        run_waited=$((run_waited + 5))
        [ "$run_waited" -lt "$1" ] || { echo "the run did not end in $1 seconds" >&2; run_logs; return 1; }
        sleep 5
    done
}

# run_sql <query>: prints the rows of a query to the database of the run.
run_sql() { docker exec "$run_name-postgres" psql -U migra -d migra -AtXq -c "$1"; }

# run_state: prints the steps with their status, in the order of the plan.
run_state() {
    run_sql "SELECT step_id || ' ' || status FROM run_step WHERE run_id = '$run' ORDER BY position" | paste -sd, -
}

# run_audit: checks the audit log and its end.
run_audit() {
    sh "$repo_root/core/verify-audit.sh" "$run_name-postgres" \
        "$(run_sql "SELECT seq || ':' || hash FROM audit_log ORDER BY seq DESC LIMIT 1")"
}

# run_pulls: prints the pull requests as "number branch-of-the-step>branch-it-goes-into", the first one first.
run_pulls() { forge_api maintainer -- list maintainer "$run_target"; }

# run_logs: shows the rules that did not hold and the end of every log, for somebody who has to find a fault.
run_logs() {
    run_sql "SELECT step_id || ' ' || attempt || ' ' || outcome || ' ' || findings FROM gate_decision ORDER BY decided_at"
    tail -n 5 "$repo_root/.data/steps/r-$run"-*/task/*.json "$repo_root/.data/steps/r-$run"-*/net/*.txt 2>/dev/null || true
    docker logs "$run_name-core" 2>&1 | tail -15
    cat "$run_tmp/runner.log" "$run_tmp"/jobs/out/*.log 2>/dev/null | tail -30
}

# run_record: prints what core answers about the run, for the tests of the console.
run_record() {
    docker exec "$run_name-core" curl -sS -D - -o /dev/null http://localhost:8080/ >"$run_tmp/headers"
    for run_path in "" "/$run" "/$run/audit" $(run_sql "SELECT '/' || run_id || '/steps/' || step_id || '/attempts/'
            || attempt || '/evidence' FROM gate_decision WHERE run_id = '$run' ORDER BY step_id, attempt"); do
        printf '/api/v1/runs%s\t' "$run_path"
        run_api "http://localhost:8080/api/v1/runs$run_path"
        echo
    done >"$run_tmp/answers"
    docker run --rm --network none -v "$repo_root/core/lib/recording.py:/recording.py:ro" -v "$run_tmp:/run-tmp:ro" \
        "$PYTHON_IMAGE" python -I -B /recording.py /run-tmp/headers /run-tmp/answers
}

# stop_core <name>: removes core and its services. It never fails.
stop_core() {
    docker rm -f "$1-core" >/dev/null 2>&1 || true
    stop_services "$1"
}

# end_run: stops everything that start_run started and removes the code of the run. It never fails.
end_run() {
    [ -z "$run_runner" ] || { kill "$run_runner" 2>/dev/null; wait "$run_runner" 2>/dev/null || true; }
    # Somebody wants to look at the console and at the pull requests.
    [ -z "$run_name" ] || [ -n "${CONSOLE_PORT:-}" ] || stop_core "$run_name"
    [ -n "${FORGE_PORT:-}" ] || stop_forge
    stop_gate
    if [ -n "$run" ]; then
        for run_left in "$repo_root/.data/steps/r-$run-"*; do
            [ ! -d "$run_left" ] || sh "$repo_root/sandbox/step.sh" remove "$(basename "$run_left")"
        done
        rm -rf "$repo_root/.data/runs/${run:?}"
    fi
    if [ -n "$run_tmp" ] && [ -n "${CONSOLE_PORT:-}" ]; then
        echo "The console is at http://127.0.0.1:$CONSOLE_PORT/ and asks for the key in $run_tmp/key"
        echo "The key that can only read is in $run_tmp/viewer.key"
    elif [ -n "$run_tmp" ]; then
        rm -rf "$run_tmp"
    fi
}
