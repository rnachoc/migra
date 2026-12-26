#!/usr/bin/env sh
# Starts core as a user would, asks for a run over its API and lets it work on the synthetic application with real
# recipes and builds. commons-lang 3 has to be ready, java.time needs the agent, and java-11 waits for java.time.
# Author: Ignacio Rodriguez Caro
# Usage: core/run-test.sh <target>   (through make test-run, after core is built)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
target=${1:?usage: core/run-test.sh <target>}
jar=$repo_root/core/target/migra-core-0.0.1-SNAPSHOT.jar
[ -f "$jar" ] || { echo "core is not built (run make test-core)" >&2; exit 65; }
MIGRA_COMPOSE_PROJECT=migra-run-test
export MIGRA_COMPOSE_PROJECT
# shellcheck source=sandbox/gate-service.sh
. "$repo_root/sandbox/gate-service.sh"
# shellcheck source=core/lib/services.sh
. "$repo_root/core/lib/services.sh"

name=migra-run-test-$$ runner='' run=''
mkdir -p "$repo_root/.data/run-test"
tmp=$(mktemp -d "$repo_root/.data/run-test/XXXXXX")
# Runs at every end: stops everything that this script started and removes its files.
cleanup() {
    [ -z "$runner" ] || { kill "$runner" 2>/dev/null; wait "$runner" 2>/dev/null || true; }
    docker rm -f "$name-core" >/dev/null 2>&1 || true
    stop_services "$name"
    stop_gate
    if [ -n "$run" ]; then
        for left in "$repo_root/.data/steps/r-$run-"*; do
            [ ! -d "$left" ] || sh "$repo_root/sandbox/step.sh" remove "$(basename "$left")"
        done
        rm -rf "$repo_root/.data/runs/${run:?}"
    fi
    rm -rf "$tmp"
}
trap cleanup EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# fail <why>: shows what there is and ends the test.
fail() {
    echo "FAIL $1"
    docker logs "$name-core" 2>&1 | tail -15
    cat "$tmp/runner.log" "$tmp"/jobs/out/*.log 2>/dev/null | tail -30
    exit 1
}

# api <curl arguments...>: calls core with the key of the operator.
api() {
    docker exec "$name-core" curl -sS -m 20 -H "X-Api-Key: $key" "$@" >"$tmp/answer" 2>"$tmp/curl.log" || return 1
    cat "$tmp/answer"
}

mkdir -p "$tmp/plans/$target" "$tmp/jobs"
cat >"$tmp/plans/$target/plan.json" <<'PLAN'
{"steps": [
  {"id": "commons-lang-3", "java_before": 8, "java_after": 8, "depends_on": []},
  {"id": "java-time", "java_before": 8, "java_after": 8, "depends_on": []},
  {"id": "java-11", "java_before": 8, "java_after": 11, "depends_on": [{"step": "java-time"}]}
]}
PLAN
sh "$repo_root/scripts/new-api-key.sh" test-operator OPERATOR >"$tmp/key"
key=$(sed -n 's/^key, for the caller: *//p' "$tmp/key")
entry=$(sed -n 's/^entry, for MIGRA_API_KEYS: *//p' "$tmp/key")

start_gate >"$tmp/up.log" 2>&1 || { cat "$tmp/up.log"; exit 1; }
start_services "$name"
# shellcheck disable=SC2086
docker run -d --name "$name-core" --network "$name" --user "$(id -u):$(id -g)" --read-only --tmpfs /tmp \
    --cap-drop ALL --security-opt no-new-privileges --memory 1g $core_env -e MIGRA_API_KEYS="$entry" \
    -e MIGRA_TARGETS_DIR=/plans -e MIGRA_JOBS_DIR=/jobs -v "$jar:/core.jar:ro" -v "$tmp/plans:/plans:ro" \
    -v "$tmp/jobs:/jobs" --entrypoint '' "$MAVEN_JDK25_IMAGE" java -jar /core.jar >/dev/null
sh "$repo_root/core/step-runner.sh" "$tmp/jobs" >"$tmp/runner.log" 2>&1 &
runner=$!
wait_for "$name-core" curl -fsS http://localhost:8080/actuator/health

api -H 'Content-Type: application/json' -d "{\"target\":\"$target\"}" http://localhost:8080/api/v1/runs >"$tmp/run"
run=$(sed -n 's/.*"id":"\([0-9a-f-]*\)".*/\1/p' "$tmp/run")
[ -n "$run" ] || fail "the run did not start: $(cat "$tmp/run")"
waited=0
until api "http://localhost:8080/api/v1/runs/$run" | grep -q '"status":"FINISHED"'; do
    waited=$((waited + 5))
    [ "$waited" -lt 900 ] || fail "the run did not end"
    sleep 5
done

# state: prints the steps with their status.
state() {
    docker exec "$name-postgres" psql -U migra -d migra -AtXq \
        -c "SELECT step_id || ' ' || status FROM run_step WHERE run_id = '$run' ORDER BY position" | paste -sd, -
}
[ "$(state)" = "commons-lang-3 READY,java-time ESCALATED,java-11 BLOCKED" ] || fail "the steps ended as: $(state)"
echo "ok   the steps ended as $(state)"
grep -rq 'commons-lang3' "$repo_root/.data/runs/$run/commons-lang-3/pom.xml" \
    "$repo_root/.data/runs/$run/commons-lang-3"/*/pom.xml || fail "the code of the ready step was not kept"
echo "ok   the code of the ready step was kept"
grep -rq 'joda' "$repo_root/.data/targets/$target/app" || fail "the original application changed"
echo "ok   the original application did not change"
end=$(docker exec "$name-postgres" psql -U migra -d migra -AtXq \
    -c "SELECT seq || ':' || hash FROM audit_log ORDER BY seq DESC LIMIT 1")
sh "$repo_root/core/verify-audit.sh" "$name-postgres" "$end" || fail "the audit log is not complete"
echo "run-test: every check passed"
