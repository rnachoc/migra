#!/usr/bin/env sh
# Applies the OpenRewrite recipes of one step of the plan to the workspace of a migration step (ADR 0014).
# They run on a copy, in the sandbox, with the Maven gate as the only network. Then only the changed files go to the
# workspace, and .data/steps/<step-id>/recipes.json says which recipe changed which file.
# Author: Ignacio Rodriguez Caro
# Usage: rewrite-worker/recipes.sh <step-id> <plan-step> <jdk>
#   step-id    a directory that sandbox/step.sh created
#   plan-step  the name of a step in plan.json, such as boot-2.7
#   jdk        the release of the application before the step, because a newer JDK lacks types that old code uses
# Exit status: 0 done, 3 the plan has no recipes for this step, 1 the recipes failed and the workspace did not change.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 3 ] || { echo "usage: rewrite-worker/recipes.sh <step-id> <plan-step> <jdk>" >&2; exit 64; }
step=$1 plan_step=$2 jdk=$3
case "$step" in ''|-*|*[!a-z0-9-]*) echo "bad step id: $step" >&2; exit 64 ;; esac
case "$plan_step" in ''|-*|*[!a-z0-9.-]*) echo "bad plan step: $plan_step" >&2; exit 64 ;; esac
step_dir=$repo_root/.data/steps/$step
[ -d "$step_dir/workspace" ] || { echo "recipes: there is no step $step" >&2; exit 65; }
# shellcheck source=rewrite-worker/lib/recipe-tools.sh
. "$repo_root/rewrite-worker/lib/recipe-tools.sh"

recipes=$(worker -- recipes "$plan_step") || exit 1
[ -n "$recipes" ] || { echo "recipes: none for $plan_step"; exit 3; }
copy=$step_dir/runs/recipes log=$step_dir/recipes.log
trap 'chmod -R u+rwX "$copy" 2>/dev/null; rm -rf "$copy"' EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM
cp -R "$step_dir/workspace" "$copy"
# The flags are a list with spaces, so they are left unquoted on purpose.
# shellcheck disable=SC2086
if ! sh "$repo_root/sandbox/run.sh" --step "$step" "$jdk" "$copy" mvn $recipe_flags \
    -Drewrite.activeRecipes="$recipes" "$REWRITE_PLUGIN:run" >"$log" 2>&1; then
    echo "recipes: $plan_step failed, the output is in $log" >&2
    exit 1
fi
worker -v "$step_dir:/step" -- take-changes "$plan_step" "$jdk" /step/workspace /step/runs/recipes /step/recipes.log \
    /step/recipes.json
