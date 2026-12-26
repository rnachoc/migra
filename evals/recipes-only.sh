#!/usr/bin/env sh
# Ablation A of docs/EVALS.md: the plan of one generated variant with the OpenRewrite recipes and nothing else.
# Each step starts from the last green one. A step is green when the build works, no test fails, at least as many tests
# run as before, and the analyzer does not ask for the step any more. The hidden oracles then look at every green step.
# Nobody repairs anything here: a step that is not green is thrown away, and the steps that depend on it are blocked.
# Author: Ignacio Rodriguez Caro
# Usage: evals/recipes-only.sh <variant> <plan-file> <output-dir>
#   After targets/build.sh <variant>, with the Maven gate running. ONLY="<step> <step>" runs just those steps.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 3 ] || { echo "usage: evals/recipes-only.sh <variant> <plan-file> <output-dir>" >&2; exit 64; }
variant=$1 plan=$2 output=$3
case "$variant" in ''|-*|*[!a-z0-9-]*) echo "bad variant name: $variant" >&2; exit 64 ;; esac
: "${PYTHON_IMAGE:?run through make}"
# shellcheck source=rewrite-worker/lib/recipe-tools.sh
. "$repo_root/rewrite-worker/lib/recipe-tools.sh"

mkdir -p "$output"
: >"$output/steps.tsv"
work=$(mktemp -d)
step=''
# Runs at every end: removes the step that is open and the last green application.
cleanup() {
    [ -z "$step" ] || sh "$repo_root/sandbox/step.sh" remove "$step"
    chmod -R u+rwX "$work" 2>/dev/null || true
    rm -rf "$work"
}
trap cleanup EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# numbers <arguments...>: runs evals/recipes_only.py on the application in $counted.
numbers() {
    docker run --rm --network none --read-only --user "$(id -u):$(id -g)" --cap-drop ALL \
        --security-opt no-new-privileges -e PYTHONDONTWRITEBYTECODE=1 -v "$repo_root/evals:/evals:ro" \
        -v "$counted:/app:ro" "$PYTHON_IMAGE" python /evals/recipes_only.py "$@"
}

# record <outcome> [reason] [files] [unresolved] [tests] [passed oracles] [oracles] [failing traps]: adds one line.
record() {
    printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$name" "$1" "${2:-}" "${3:-}" "${4:-}" "${5:-}" "${6:-}" "${7:-}" \
        "${8:-}" >>"$output/steps.tsv"
    echo "$variant $name: $1${2:+ ($2)}"
}

# why_red <log>: says at which point the build stopped.
why_red() {
    if grep -q 'COMPILATION ERROR' "$1"; then echo compile
    elif grep -q 'There are test failures' "$1"; then echo tests
    elif grep -qE 'problems were encountered while processing the POMs|Non-resolvable' "$1"; then echo pom
    elif grep -qE 'Could not (resolve|find|transfer)|status code: 403|Forbidden' "$1"; then echo missing-artifact
    else echo build
    fi
}

# oracles <java> <app-dir>: sets passed, total and traps. An application that does not start passes none of them.
oracles() {
    image=$(eval "echo \$MAVEN_JDK${1}_IMAGE")
    APP_DIR=$2 APP_IMAGE=$image sh "$repo_root/targets/oracle-run.sh" "$variant" >"$output/$name.oracles.log" 2>&1 || true
    traps=$(sed -n 's/^.* (trap \([0-9]*\)): FAIL .*/\1/p' "$output/$name.oracles.log" | sort -nu | paste -sd, -)
    total=$(grep -c '"trap"' "$repo_root/.data/oracle-store/$variant/cases.json" || true)
    passed=$(sed -n 's|^oracles .*: \([0-9]*\)/[0-9]* passed$|\1|p' "$output/$name.oracles.log")
    passed=${passed:-0}
}

# run_step: one step of the plan, from the recipes to the oracles.
run_step() {
    status=0
    sh "$repo_root/sandbox/step.sh" create "$step" "$java_after" "$work/app" >/dev/null
    sh "$repo_root/rewrite-worker/recipes.sh" "$step" "$name" "$java_before" >"$output/$name.recipes.log" 2>&1 || status=$?
    step_dir=$repo_root/.data/steps/$step
    case "$status" in
        0) ;;
        3) record no-recipes; return ;;
        *) cp "$step_dir/recipes.log" "$output/$name.recipes.log" 2>/dev/null || true; record recipes-failed; return ;;
    esac
    cp "$step_dir/recipes.json" "$output/$name.json"
    files=$(sed -n 's/^\([0-9]*\) files changed.*/\1/p' "$output/$name.recipes.log")
    unresolved=$(sed -n 's/.*, \([0-9]*\) artifacts not found$/\1/p' "$output/$name.recipes.log")

    build=$step_dir/runs/build log=$output/$name.build.log
    cp -R "$step_dir/workspace" "$build"
    # The analyzer needs the libraries afterwards, so they go to the workspace and not to memory.
    # shellcheck disable=SC2086
    sh "$repo_root/sandbox/run.sh" --step "$step" "$java_after" "$build" \
        mvn -fae -Dmaven.repo.local=/workspace/.m2 clean verify $evidence_goals >"$log" 2>&1 \
        || { record red "$(why_red "$log")" "$files" "$unresolved"; return; }
    counted=$build
    read -r ran failed <<EOF
$(numbers tests /app)
EOF
    [ "$failed" -eq 0 ] || { record red tests "$files" "$unresolved" "$ran"; return; }
    [ "$ran" -ge "$tests_before" ] || { record red fewer-tests "$files" "$unresolved" "$ran"; return; }
    needed=$(worker -v "$build:/workspace:ro" -- needed /workspace /workspace/.m2)
    case " $needed " in
        *" $name "*) record goal-not-reached '' "$files" "$unresolved" "$ran"; return ;;
    esac
    oracles "$java_after" "$build"
    record green '' "$files" "$unresolved" "$ran" "$passed" "$total" "$traps"
    chmod -R u+rwX "$work/app"
    rm -rf "$work/app"
    cp -R "$step_dir/workspace" "$work/app"
    green="$green$name "
}

counted=$repo_root/.data/build/$variant/app
[ -d "$counted" ] || { echo "no build of $variant (run targets/build.sh)" >&2; exit 65; }
tests_before=$(numbers tests /app | cut -d' ' -f1)
cp -R "$repo_root/.data/targets/$variant/app" "$work/app"
cp "$plan" "$work/plan.json"
worker -v "$work/plan.json:/plan.json:ro" -- steps /plan.json >"$work/steps"

green=' ' position=0
while read -r name java_before java_after before <&4; do
    position=$((position + 1))
    case " ${ONLY:-$name} " in *" $name "*) ;; *) continue ;; esac
    blocker=''
    # In a run with some steps only, the others count as done.
    if [ -z "${ONLY:-}" ] && [ "$before" != - ]; then
        for needed_step in $(echo "$before" | tr , ' '); do
            case "$green" in *" $needed_step "*) ;; *) blocker=$needed_step; break ;; esac
        done
    fi
    if [ -n "$blocker" ]; then record blocked "$blocker"; continue; fi
    step="a-$variant-$position-$$"
    run_step </dev/null
    sh "$repo_root/sandbox/step.sh" remove "$step"
    step=''
done 4<"$work/steps"
