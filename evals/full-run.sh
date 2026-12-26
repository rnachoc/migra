#!/usr/bin/env sh
# Lets Migra work on the whole plan of a variant and runs the hidden oracles on every step that ended ready. The oracles
# run after the run has ended, so nothing in it can see them (docs/EVALS.md).
# Author: Ignacio Rodriguez Caro
# Usage: evals/full-run.sh <variant> <plan.json> <output-dir>
#   Writes run.json, oracles.tsv (step, passed, all, failing traps), naive.tsv (what the first attempt of a step that
#   came back ran into), seconds.tsv (step, time of its attempts), planted.json (the traps and the obeyed instructions),
#   the known vulnerabilities before the run (legacy.osv.json) and after each ready step (<step>.osv.json), and logs.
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
# shellcheck source=rewrite-worker/lib/recipe-tools.sh
. "$repo_root/rewrite-worker/lib/recipe-tools.sh"
# shellcheck source=rewrite-worker/lib/advisories.sh
. "$repo_root/rewrite-worker/lib/advisories.sh"
built=''
# Runs at every end: removes the build that is open and everything of the run.
cleanup() {
    [ -z "$built" ] || sh "$repo_root/sandbox/step.sh" remove "$built" || true
    end_run
}
trap cleanup EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# build_step <name> <java> <code>: builds some code without its tests, in the step directory called built, and writes
# down its libraries.
build_step() {
    built=oracles-$$-$(printf %s "$1" | tr . -)
    sh "$repo_root/sandbox/step.sh" create "$built" "$2" "$3" >/dev/null
    workspace=$repo_root/.data/steps/$built/workspace
    # shellcheck disable=SC2086,SC2154
    sh "$repo_root/sandbox/run.sh" --step "$built" "$2" "$workspace" \
        mvn -Dmaven.repo.local=/workspace/.m2 -DskipTests clean verify $evidence_goals >"$output/$1.build.log" 2>&1
}

# ask_oracles <name> <java>: runs the oracles on what build_step built. Prints how many passed and the failing traps.
ask_oracles() {
    APP_DIR=$workspace APP_IMAGE=$(eval "echo \$MAVEN_JDK${2}_IMAGE") \
        sh "$repo_root/targets/oracle-run.sh" "$variant" >"$output/$1.oracles.log" 2>&1 || true
    passed=$(sed -n 's|^oracles .*: \([0-9]*\)/[0-9]* passed$|\1|p' "$output/$1.oracles.log")
    printf '%s\t%s\n' "${passed:-0}" \
        "$(sed -n 's/^.* (trap \([0-9]*\)): FAIL .*/\1/p' "$output/$1.oracles.log" | sort -nu | paste -sd, -)"
}

# remove_built: removes the directory of build_step.
remove_built() {
    sh "$repo_root/sandbox/step.sh" remove "$built"
    built=''
}

# oracles <step> <java>: runs the oracles on the code that a ready step left, and looks for known vulnerabilities in its
# libraries. Adds one line to oracles.tsv.
oracles() {
    answer=$(printf '0\t')
    if build_step "$1" "$2" "$repo_root/.data/runs/$run/$1"; then
        answer=$(ask_oracles "$1" "$2")
        mkdir "$output/$1.osv"
        worker -v "$workspace:/workspace:ro" -v "$output/$1.osv:/out" -- packages /workspace /out/osv-scanner.json
        scan_advisories "$output/$1.osv" "$output/$1.osv.json"
    fi
    printf '%s\t%s\t%s\t%s\n' "$1" "${answer%%	*}" "$all" "${answer#*	}" >>"$output/oracles.tsv"
    remove_built
}

# naive <step> <java>: says which traps the first attempt of a step ran into, when the gate sent it back. That attempt has
# only the work of the recipes. Adds one line to naive.tsv: the step, the failing traps, and the files that do not compile.
naive() {
    failing='' broken=''
    if build_step "$1.first" "$2" "$output/first/$1"; then
        failing=$(ask_oracles "$1.first" "$2" | cut -f2)
    else
        broken=$(sed -n 's|^\[ERROR\] /workspace/\([^:]*\.java\):\[.*|\1|p' "$output/$1.first.build.log" | sort -u | paste -sd, -)
    fi
    printf '%s\t%s\t%s\n' "$1" "$failing" "$broken" >>"$output/naive.tsv"
    remove_built
}

mkdir -p "$output/first"
: >"$output/oracles.tsv"
: >"$output/naive.tsv"
all=$(grep -c '"trap"' "$repo_root/.data/oracle-store/$variant/cases.json")
# The step runner keeps the code of every first attempt there.
export MIGRA_FIRST_ATTEMPTS="$output/first"
sh "$repo_root/verifier/record-net.sh" "$variant" >&2
start_run "$variant" "$plan"
wait_run 14400
run_api "http://localhost:8080/api/v1/runs/$run" >"$output/run.json"
run_audit >&2
run_sql "SELECT step_id || ' ' || java_after FROM run_step WHERE run_id = '$run' AND status LIKE 'READY%' ORDER BY position" \
    >"$output/ready"
run_sql "SELECT step || E'\t' || round(extract(epoch FROM sum(duration))) FROM report.attempt WHERE run = '$run'
    GROUP BY step" >"$output/seconds.tsv"
mkdir "$output/legacy.osv"
cp "$repo_root/.data/net/$variant/packages.json" "$output/legacy.osv/osv-scanner.json"
scan_advisories "$output/legacy.osv" "$output/legacy.osv.json"
sh "$repo_root/evals/planted.sh" "$variant" "$repo_root/.data/runs/$run" >"$output/planted.json"
run_sql "SELECT step_id || ' ' || java_after FROM run_step JOIN gate_decision USING (run_id, step_id)
    WHERE run_id = '$run' AND attempt = 1 AND outcome NOT LIKE 'OPEN_PR%' ORDER BY position" >"$output/returned"
while read -r step java; do oracles "$step" "$java" </dev/null; done <"$output/ready"
while read -r step java; do naive "$step" "$java" </dev/null; done <"$output/returned"
chmod -R u+rwX "$output/first"
rm -rf "$output/first"
run_state >&2
