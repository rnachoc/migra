#!/usr/bin/env sh
# Ablation A of docs/EVALS.md: the plan of one generated variant with the OpenRewrite recipes and nothing else.
# Each step starts from the last green one. A step is green when the build works, no test fails, at least as many tests
# run as before, and the analyzer does not ask for the step any more. The hidden oracles then look at every green step.
# Nobody repairs anything here: a step that is not green is thrown away, and the steps that depend on it are blocked.
# With AGENT_ATTEMPTS it is ablation B: the agent repairs until the build works and no test fails, and nobody checks more
# than that. There is no safety net and no gate.
# Author: Ignacio Rodriguez Caro
# Usage: evals/recipes-only.sh <variant> <plan-file> <output-dir>
#   The variant can also be an open source target, which has no oracles.
#   After targets/build.sh <variant>, with the Maven gate running. ONLY="<step> <step>" runs just those steps.
#   AGENT_ATTEMPTS is how many times the agent may try to repair a step, 0 by default. It needs the agent image and the
#   tool server.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 3 ] || { echo "usage: evals/recipes-only.sh <variant> <plan-file> <output-dir>" >&2; exit 64; }
variant=$1 plan=$2 output=$3
case "$variant" in ''|-*|*[!a-z0-9-]*) echo "bad variant name: $variant" >&2; exit 64 ;; esac
# shellcheck source=rewrite-worker/lib/recipe-tools.sh
. "$repo_root/rewrite-worker/lib/recipe-tools.sh"

mkdir -p "$output"
: >"$output/steps.tsv"
work=$(mktemp -d)
step='' agent_attempts=${AGENT_ATTEMPTS:-0}
# Runs at every end: removes the step that is open and the last green application.
cleanup() {
    [ -z "$step" ] || sh "$repo_root/sandbox/step.sh" remove "$step"
    chmod -R u+rwX "$work" 2>/dev/null || true
    rm -rf "$work"
}
trap cleanup EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# record <outcome> [reason] [files] [unresolved] [tests] [passed oracles] [oracles] [failing traps]: adds one line. The
# attempts of the agent and its tokens end it, if there is an agent.
record() {
    printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$name" "$1" "${2:-}" "${3:-}" "${4:-}" "${5:-}" \
        "${6:-}" "${7:-}" "${8:-}" "$repairs" "$tokens" >>"$output/steps.tsv"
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

# oracles <java> <app-dir>: sets passed, total and traps. An application that does not start passes none of them, and an
# open source one has none.
oracles() {
    passed='' total='' traps=''
    [ -d "$repo_root/.data/oracle-store/$variant" ] || return 0
    image=$(eval "echo \$MAVEN_JDK${1}_IMAGE")
    APP_DIR=$2 APP_IMAGE=$image sh "$repo_root/targets/oracle-run.sh" "$variant" >"$output/$name.oracles.log" 2>&1 || true
    traps=$(sed -n 's/^.* (trap \([0-9]*\)): FAIL .*/\1/p' "$output/$name.oracles.log" | sort -nu | paste -sd, -)
    total=$(grep -c '"trap"' "$repo_root/.data/oracle-store/$variant/cases.json" || true)
    passed=$(sed -n 's|^oracles .*: \([0-9]*\)/[0-9]* passed$|\1|p' "$output/$name.oracles.log")
    passed=${passed:-0}
}

# value <fact>: prints a fact of the step, or nothing.
value() { sed -n "s/^$1 //p" "$output/$name.facts"; }

# measure <attempt>: the recipes or the agent, then a build.
measure() {
    sh "$repo_root/verifier/measure-step.sh" "$step" "$name" "$java_before" "$java_after" "$1" "$legacy" \
        >"$output/$name.facts" 2>>"$output/$name.errors.log"
}

# works: says if the build of the last attempt works and no test fails. This is all that ablation B asks for.
works() { [ "$(value build.exit_status)" = 0 ] && [ "$(value tests.failed)" = 0 ]; }

# run_step: one step of the plan, from the recipes to the oracles.
run_step() {
    recipes=$(worker -- recipes "$name")
    [ -n "$recipes" ] || [ "$agent_attempts" -gt 0 ] || { record no-recipes; return; }
    sh "$repo_root/sandbox/step.sh" create "$step" "$java_after" "$work/app" >/dev/null
    step_dir=$repo_root/.data/steps/$step
    : >"$output/$name.errors.log"
    measure 1
    [ "$agent_attempts" -eq 0 ] || repairs=0 tokens=0
    while [ "${repairs:-0}" -lt "$agent_attempts" ] && [ "$(value recipes.exit_status)" = 0 ] && ! works; do
        repairs=$((repairs + 1))
        measure $((repairs + 1))
        tokens=$((tokens + $(value agent.tokens)))
        # Nothing changed, so there was no build and another attempt would end in the same way.
        [ "$(value agent.gave_up)" = 0 ] || break
    done
    for file in recipes.log recipes.json build.log; do
        [ ! -f "$step_dir/$file" ] || cp "$step_dir/$file" "$output/$name.$file"
    done
    files=$(value recipes.files) unresolved=$(value recipes.unresolved) ran=$(value tests.run)
    if [ "$(value recipes.exit_status)" != 0 ]; then
        record recipes-failed
    elif [ -n "$repairs" ] && [ "$(value agent.gave_up)" != 0 ]; then
        record red gave-up "$files" "$unresolved"
    elif [ "$(value build.exit_status)" != 0 ]; then
        record red "$(why_red "$output/$name.build.log")" "$files" "$unresolved"
    elif [ "$(value tests.failed)" != 0 ]; then
        record red tests "$files" "$unresolved" "$ran"
    elif [ -z "$repairs" ] && [ "$ran" -lt "$(value tests.before)" ]; then
        record red fewer-tests "$files" "$unresolved" "$ran"
    elif [ -z "$repairs" ] && [ "$(value goal.missing)" != 0 ]; then
        record goal-not-reached '' "$files" "$unresolved" "$ran"
    else
        oracles "$java_after" "$step_dir/runs/build"
        record green '' "$files" "$unresolved" "$ran" "$passed" "$total" "$traps"
        chmod -R u+rwX "$work/app"
        rm -rf "$work/app"
        cp -R "$step_dir/workspace" "$work/app"
        green="$green$name "
    fi
}

legacy=$repo_root/.data/build/$variant/app
[ -d "$legacy" ] || { echo "no build of $variant (run targets/build.sh)" >&2; exit 65; }
cp -R "$repo_root/.data/targets/$variant/app" "$work/app"
cp "$plan" "$work/plan.json"
worker -v "$work/plan.json:/plan.json:ro" -- steps /plan.json >"$work/steps"

green=' ' position=0
while read -r name java_before java_after before <&4; do
    position=$((position + 1)) repairs='' tokens=''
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
