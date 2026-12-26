#!/usr/bin/env sh
# Lets core work on the synthetic application with real recipes, builds and the agent without a key. commons-lang 3 is
# ready with the recipes, java.time is ready with what the agent repairs, boot-4.2 goes to a person because no rule
# knows it, and build-plugins waits for it.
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
  {"id": "boot-4.2", "java_before": 8, "java_after": 8, "depends_on": []},
  {"id": "build-plugins", "java_before": 8, "java_after": 8, "depends_on": [{"step": "boot-4.2"}]}
]}
PLAN
start_run "$target" "$plan"
wait_run 1500

[ "$(run_state)" = "commons-lang-3 READY,java-time READY,boot-4.2 ESCALATED,build-plugins BLOCKED" ] \
    || fail "the steps ended as: $(run_state)"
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
run_audit || fail "the audit log is not complete"
echo "run-test: every check passed"
