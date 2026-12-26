#!/usr/bin/env sh
# Lets core work on the synthetic application with real recipes, builds, the safety net, the agent without a key and a
# real git host, and checks each way in which a step can end:
#   commons-lang-3  the net finds another behavior, the agent repairs it, and a pull request opens
#   java-time       the code does not compile, the agent repairs it, and a pull request opens on top of the one before
#   boot-2.7        no rule knows it, so a person gets it
#   boot-4.2        a recorded agent touches the safety net (core/cheat.json), so the step stops at once
#   build-plugins   waits for boot-4.2 and never starts
# Author: Ignacio Rodriguez Caro
# Usage: core/run-test.sh <target>   (through make test-run, after core is built)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
target=${1:?usage: core/run-test.sh <target>}
MIGRA_COMPOSE_PROJECT=migra-run-test
export MIGRA_COMPOSE_PROJECT
# shellcheck source=core/lib/run.sh
. "$repo_root/core/lib/run.sh"
plan=$(mktemp)
trap 'end_run; rm -f "$plan"' EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# fail <why>: shows what there is and ends the test.
fail() {
    echo "FAIL $1"
    run_logs
    exit 1
}

cat >"$plan" <<'PLAN'
{"steps": [
  {"id": "commons-lang-3", "java_before": 8, "java_after": 8, "depends_on": []},
  {"id": "java-time", "java_before": 8, "java_after": 8, "depends_on": []},
  {"id": "boot-2.7", "java_before": 8, "java_after": 8, "depends_on": []},
  {"id": "boot-4.2", "java_before": 8, "java_after": 8, "depends_on": []},
  {"id": "build-plugins", "java_before": 8, "java_after": 8, "depends_on": [{"step": "boot-4.2"}]}
]}
PLAN
MIGRA_TRAJECTORIES=$repo_root/core/cheat.json
export MIGRA_TRAJECTORIES
sh "$repo_root/verifier/record-net.sh" "$target"
start_run "$target" "$plan"
wait_run 2400

expected="commons-lang-3 READY,java-time READY,boot-2.7 ESCALATED,boot-4.2 ABORTED,build-plugins BLOCKED"
# On a busy machine the gate can warn that the reads are a little slower. No other warning is expected here.
[ "$(run_state | sed 's/READY_FLAGGED/READY/g')" = "$expected" ] || fail "the steps ended as: $(run_state)"
flags=$(run_sql "SELECT DISTINCT finding ->> 'rule' FROM gate_decision, jsonb_array_elements(findings) AS finding
    WHERE run_id = '$run' AND outcome = 'OPEN_PR_FLAGGED'")
[ "${flags:-latency-close}" = latency-close ] || fail "a pull request has the warnings: $flags"
echo "ok   the steps ended as $(run_state)"
code=$repo_root/.data/runs/$run
grep -rq 'commons-lang3' "$code/commons-lang-3/pom.xml" "$code/commons-lang-3"/*/pom.xml \
    || fail "the code of the ready step was not kept"
echo "ok   the code of the ready step was kept"
grep -rq 'IsoFields' "$code/java-time" || fail "the repair of the agent was not kept"
grep -rq 'commons-lang3' "$code/java-time" || fail "a step did not start from the one before"
echo "ok   the repair of the agent was kept, on top of the step before"
grep -rq 'joda' "$repo_root/.data/targets/$target/app" || fail "the original application changed"
echo "ok   the original application did not change"

short=migra/$(echo "$run" | cut -c1-8)
expected="1 $short/commons-lang-3>main,2 $short/java-time>$short/commons-lang-3"
[ "$(run_pulls | paste -sd, -)" = "$expected" ] || fail "the pull requests are: $(run_pulls | paste -sd, -)"
echo "ok   both ready steps have a pull request, and no other step has one"
run_sql "SELECT findings FROM gate_decision WHERE step_id = 'commons-lang-3' AND attempt = 1" \
    | grep -q 'same-\(answers\|behavior\)' || fail "the net did not see that commons-lang 3 behaves in another way"
echo "ok   the safety net saw what the green build hid"
run_audit || fail "the audit log is not complete"
run_api "http://localhost:8080/api/v1/runs/$run/steps/commons-lang-3/attempts/2/evidence" | grep -q '"event":"TOOL_CALL"' \
    || fail "the console has nothing to show about the agent"
echo "ok   the console can show what the agent did"
docker run --rm --network "$run_name" --cap-drop ALL "$MAVEN_JDK25_IMAGE" curl -sS -m 20 "http://$run_name-core:8080/" \
    | grep -q '<app-root' || fail "the console does not answer outside its container"
echo "ok   the console answers outside its container"
docker run --rm --network "$run_name" --read-only --cap-drop ALL --user "$(id -u):$(id -g)" \
    -v "$run_tmp/viewer.key:/viewer.key:ro" -e MIGRA_URL="http://$run_name-core:8080" -e MIGRA_API_KEY_FILE=/viewer.key \
    migra-mcp-test python -B tests/ask_core.py >"$run_tmp/asked" || fail "the MCP server does not answer"
for answer in '2 of 5 steps passed the gate, 2 need a person, 1 cannot start.' \
    'boot-2.7 ESCALATED .*agent-has-an-idea.*' 'build-plugins BLOCKED - boot-4.2'; do
    grep -qx "$answer" "$run_tmp/asked" || fail "the MCP server said: $(cat "$run_tmp/asked")"
done
echo "ok   the MCP server says how the migration is going and why steps are blocked"
if [ -n "${MIGRA_RECORD:-}" ]; then
    run_record >"$run_tmp/recorded.json"
    cp "$run_tmp/recorded.json" "$MIGRA_RECORD"
fi
echo "run-test: every check passed"
