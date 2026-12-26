#!/usr/bin/env sh
# Measures ablation A (docs/EVALS.md) on some targets at the same time and prints the JSON report. With AGENT_ATTEMPTS it
# measures ablation B.
# Author: Ignacio Rodriguez Caro
# Usage: evals/recipes-report.sh <target>...   (through make recipes-report or make eval, targets of one set)
#   EVALS_COMMAND is the command that the report names, "make recipes-report" by default.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -gt 0 ] || { echo "usage: evals/recipes-report.sh <target>..." >&2; exit 64; }
MIGRA_COMPOSE_PROJECT=migra-recipes
export MIGRA_COMPOSE_PROJECT
# shellcheck source=sandbox/gate-service.sh
. "$repo_root/sandbox/gate-service.sh"
# shellcheck source=evals/lib/report.sh
. "$repo_root/evals/lib/report.sh"

mkdir -p "$repo_root/.data/recipes-only"
run=$(mktemp -d "$repo_root/.data/recipes-only/run-XXXXXX")
trap stop_gate EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM
start_gate >"$run/up.log" 2>&1 || { cat "$run/up.log" >&2; exit 1; }

running=''
for target; do
    sh "$repo_root/evals/recipes-only.sh" "$target" "$(plan_of "$target")" "$run/$target" >&2 &
    running="$running $!"
done
failed=0
for process in $running; do wait "$process" || failed=1; done
[ "$failed" -eq 0 ] || { echo "recipes-report: a target could not be measured, see $run" >&2; exit 1; }

ablation="A, recipes only" mode="keyless baseline"
[ "${AGENT_ATTEMPTS:-0}" -eq 0 ] || { ablation="B, agent alone" mode=$(mode_of_agent); }
print_report recipes_only "$run" "$ablation" "$mode" "${EVALS_COMMAND:-make recipes-report}" "$@"
