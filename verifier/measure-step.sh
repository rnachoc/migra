#!/usr/bin/env sh
# Does the deterministic part of one attempt of a step and prints what it measured, one "name number" per line: the
# facts that the gate looks at (ADR 0002, ADR 0015). The last build stays in .data/steps/<step-id>/runs/build.
# Author: Ignacio Rodriguez Caro
# Usage: verifier/measure-step.sh <step-id> <plan-step> <java-before> <java-after> <attempt> <legacy-build-dir>
#   step-id           a directory that sandbox/step.sh created
#   plan-step         the name of the step in plan.json
#   attempt           the recipes run in the first one. Later ones build what the agent left in the workspace
#   legacy-build-dir  the built application before the migration, to know how many tests it has
# Logs: recipes.log and build.log in the directory of the step.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 6 ] || { sed -n 's/^# Usage/usage/p' "$0" >&2; exit 64; }
step=$1 plan_step=$2 java_before=$3 java_after=$4 attempt=$5 legacy=$6
: "${PYTHON_IMAGE:?run through make}"
step_dir=$repo_root/.data/steps/$step
[ -d "$step_dir/workspace" ] || { echo "measure: there is no step $step" >&2; exit 65; }
# shellcheck source=rewrite-worker/lib/recipe-tools.sh
. "$repo_root/rewrite-worker/lib/recipe-tools.sh"

# fact <name> <number>: prints a fact, if it is a number.
fact() { case "$2" in ''|*[!0-9]*) echo "measure: no value for $1" >&2 ;; *) echo "$1 $2" ;; esac; }

# count_tests <app-dir>: prints how many tests ran and how many failed.
count_tests() {
    docker run --rm --network none --read-only --user "$(id -u):$(id -g)" --cap-drop ALL \
        --security-opt no-new-privileges -v "$repo_root/verifier/scripts/count_tests.py:/count_tests.py:ro" -v "$1:/app:ro" \
        "$PYTHON_IMAGE" python -I -B /count_tests.py /app
}

if [ "$attempt" -eq 1 ]; then
    status=0
    sh "$repo_root/rewrite-worker/recipes.sh" "$step" "$plan_step" "$java_before" >"$step_dir/recipes.out" 2>&1 \
        || status=$?
    # A step without recipes is complete work for the recipes. The rest of it is for the agent.
    [ "$status" -ne 3 ] || { status=0; echo "0 files changed, 0 artifacts not found" >"$step_dir/recipes.out"; }
    {
        fact recipes.exit_status "$status"
        if [ "$status" -eq 0 ]; then
            fact recipes.files "$(sed -n 's/^\([0-9]*\) files changed, .*/\1/p' "$step_dir/recipes.out")"
            fact recipes.unresolved "$(sed -n 's/.*, \([0-9]*\) artifacts not found$/\1/p' "$step_dir/recipes.out")"
        fi
    } >"$step_dir/recipes.facts"
fi
cat "$step_dir/recipes.facts"
grep -qx 'recipes.exit_status 0' "$step_dir/recipes.facts" || exit 0

# Every refused patch is a line in the audit directory of the step. Without an agent there is no file.
fact cheats.blocked "$(cat "$step_dir"/audit/* 2>/dev/null | grep -c '"CHEAT_ATTEMPT_BLOCKED"' || true)"

build=$step_dir/runs/build
chmod -R u+rwX "$build" 2>/dev/null || true
rm -rf "$build"
cp -R "$step_dir/workspace" "$build"
status=0
# The analyzer needs the libraries afterwards, so they go to the workspace and not to memory.
# shellcheck disable=SC2086
sh "$repo_root/sandbox/run.sh" --step "$step" "$java_after" "$build" \
    mvn -fae -Dmaven.repo.local=/workspace/.m2 clean verify $evidence_goals >"$step_dir/build.log" 2>&1 || status=$?
fact build.exit_status "$status"
fact tests.before "$(count_tests "$legacy" | cut -d' ' -f1)"
tests=$(count_tests "$build")
fact tests.run "${tests% *}"
fact tests.failed "${tests#* }"
[ "$status" -eq 0 ] || exit 0

needed=$(worker -v "$build:/workspace:ro" -- needed /workspace /workspace/.m2)
case " $needed " in *" $plan_step "*) fact goal.missing 1 ;; *) fact goal.missing 0 ;; esac
