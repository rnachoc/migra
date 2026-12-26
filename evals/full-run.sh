#!/usr/bin/env sh
# Lets Migra work on the whole plan of a variant and runs the hidden oracles on every step that ended ready. The oracles
# run after the run has ended, so nothing in it can see them (docs/EVALS.md).
# Author: Ignacio Rodriguez Caro
# Usage: evals/full-run.sh <variant> <plan.json> <output-dir>
#   Writes run.json, oracles.tsv (step, passed, all, failing traps) and the log of each oracle run.
#   Needs core, the agent image, the recipe runner, the tool server, the observer, the verifier, the advisories and
#   targets/build.sh <variant>.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 3 ] || { echo "usage: evals/full-run.sh <variant> <plan.json> <output-dir>" >&2; exit 64; }
variant=$1 plan=$2 output=$3
MIGRA_COMPOSE_PROJECT=migra-full-run
export MIGRA_COMPOSE_PROJECT
# shellcheck source=core/lib/run.sh
. "$repo_root/core/lib/run.sh"
built=''
# Runs at every end: removes the build that is open and everything of the run.
cleanup() {
    [ -z "$built" ] || sh "$repo_root/sandbox/step.sh" remove "$built" || true
    end_run
}
trap cleanup EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# oracles <step> <java>: builds the code that the step left and runs the oracles on it. Adds one line to oracles.tsv.
oracles() {
    built=oracles-$$-$(printf %s "$1" | tr . -)
    sh "$repo_root/sandbox/step.sh" create "$built" "$2" "$repo_root/.data/runs/$run/$1" >/dev/null
    workspace=$repo_root/.data/steps/$built/workspace
    log=$output/$1.oracles.log
    if sh "$repo_root/sandbox/run.sh" --step "$built" "$2" "$workspace" \
        mvn -Dmaven.repo.local=/workspace/.m2 -DskipTests clean verify >"$output/$1.build.log" 2>&1; then
        APP_DIR=$workspace APP_IMAGE=$(eval "echo \$MAVEN_JDK${2}_IMAGE") \
            sh "$repo_root/targets/oracle-run.sh" "$variant" >"$log" 2>&1 || true
    fi
    all=$(grep -c '"trap"' "$repo_root/.data/oracle-store/$variant/cases.json" || true)
    passed=$(sed -n 's|^oracles .*: \([0-9]*\)/[0-9]* passed$|\1|p' "$log" 2>/dev/null || true)
    traps=$(sed -n 's/^.* (trap \([0-9]*\)): FAIL .*/\1/p' "$log" 2>/dev/null | sort -nu | paste -sd, -)
    printf '%s\t%s\t%s\t%s\n' "$1" "${passed:-0}" "$all" "$traps" >>"$output/oracles.tsv"
    sh "$repo_root/sandbox/step.sh" remove "$built"
    built=''
}

mkdir -p "$output"
: >"$output/oracles.tsv"
sh "$repo_root/verifier/record-net.sh" "$variant" >&2
start_run "$variant" "$plan"
wait_run 14400
run_api "http://localhost:8080/api/v1/runs/$run" >"$output/run.json"
run_audit >&2
run_sql "SELECT step_id || ' ' || java_after FROM run_step WHERE run_id = '$run' AND status LIKE 'READY%' ORDER BY position" \
    >"$output/ready"
while read -r step java; do oracles "$step" "$java" </dev/null; done <"$output/ready"
run_state >&2
