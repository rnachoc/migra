#!/usr/bin/env sh
# Runs the recipes of two steps on the variant with every trap, through the Maven gate: one ends green and the other
# leaves code that does not compile. It also checks that a run that fails does not touch the workspace.
# Author: Ignacio Rodriguez Caro
# Usage: evals/recipes-test.sh <variant>   (through make test-recipes)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
variant=${1:?usage: evals/recipes-test.sh <variant>}
MIGRA_COMPOSE_PROJECT=migra-recipes-test
export MIGRA_COMPOSE_PROJECT
# shellcheck source=sandbox/gate-service.sh
. "$repo_root/sandbox/gate-service.sh"

tmp=$(mktemp -d)
broken=recipes-broken-$$
# Runs at every end: stops the gate and removes the step and the logs.
cleanup() {
    sh "$repo_root/sandbox/step.sh" remove "$broken" >/dev/null 2>&1 || true
    stop_gate
    rm -rf "$tmp"
}
trap cleanup EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM
failures=0

# check <what> <command...>: runs a command that has to succeed.
check() {
    what=$1
    shift
    if "$@" >/dev/null 2>&1; then echo "ok   $what"; else echo "FAIL $what"; failures=$((failures + 1)); fi
}

start_gate >"$tmp/up.log" 2>&1 || { cat "$tmp/up.log"; exit 1; }
plan=$repo_root/rewrite-worker/golden/dev-0/plan.json
ONLY=commons-lang-3 sh "$repo_root/evals/recipes-only.sh" "$variant" "$plan" "$tmp/lang" >"$tmp/lang.log" 2>&1 &
lang=$!
ONLY=java-time sh "$repo_root/evals/recipes-only.sh" "$variant" "$plan" "$tmp/time" >"$tmp/time.log" 2>&1 &
time=$!
# Ablation B: the same step with the agent, and nobody who looks at the behavior.
ONLY=java-time AGENT_ATTEMPTS=2 sh "$repo_root/evals/recipes-only.sh" "$variant" "$plan" "$tmp/alone" \
    >"$tmp/alone.log" 2>&1 &
alone=$!

# A POM that is not XML stops Maven before any recipe runs.
mkdir -p "$tmp/app/src"
echo 'not xml' >"$tmp/app/pom.xml"
echo 'class A { }' >"$tmp/app/src/A.java"
sh "$repo_root/sandbox/step.sh" create "$broken" 8 "$tmp/app" >/dev/null
status=0
sh "$repo_root/rewrite-worker/recipes.sh" "$broken" commons-lang-3 8 >"$tmp/broken.log" 2>&1 || status=$?
check "a run that fails says so" [ "$status" -eq 1 ]
check "a run that fails leaves the workspace as it was" diff -r "$tmp/app" "$repo_root/.data/steps/$broken/workspace"
check "a run that fails writes no report" [ ! -e "$repo_root/.data/steps/$broken/recipes.json" ]
check "a run that fails leaves no copy behind" [ ! -e "$repo_root/.data/steps/$broken/runs/recipes" ]
status=0
sh "$repo_root/rewrite-worker/recipes.sh" "$broken" boot-4.2 8 >"$tmp/none.log" 2>&1 || status=$?
check "a step without recipes says so" [ "$status" -eq 3 ]

wait "$lang" || { cat "$tmp/lang.log"; failures=$((failures + 1)); }
wait "$time" || { cat "$tmp/time.log"; failures=$((failures + 1)); }
wait "$alone" || { cat "$tmp/alone.log"; failures=$((failures + 1)); }
cat "$tmp/lang/steps.tsv" "$tmp/time/steps.tsv" "$tmp/alone/steps.tsv"
tab=$(printf '\t')
check "commons-lang 3 is green with recipes only" grep -q "^commons-lang-3${tab}green${tab}" "$tmp/lang/steps.tsv"
check "its report names the recipe that changed a file" \
    grep -q 'org.openrewrite.apache.commons.lang' "$tmp/lang/commons-lang-3.recipes.json"
check "java.time does not compile with recipes only" grep -q "^java-time${tab}red${tab}compile" "$tmp/time/steps.tsv"
check "java.time is green with the agent alone" grep -q "^java-time${tab}green${tab}.*${tab}1${tab}0$" "$tmp/alone/steps.tsv"
check "no artifact was missing" sh -c "cut -f5 '$tmp/lang/steps.tsv' '$tmp/time/steps.tsv' | grep -vx 0 | wc -l | grep -qx 0"

if [ "$failures" -gt 0 ]; then
    for log in "$tmp"/*.log "$tmp"/lang/*.log "$tmp"/time/*.log "$tmp"/alone/*.log; do echo "--- $log"; tail -15 "$log"; done
    echo "recipes-test: $failures checks failed"
    exit 1
fi
echo "recipes-test: every check passed"
