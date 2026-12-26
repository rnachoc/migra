#!/usr/bin/env sh
# Measures ablation A (docs/EVALS.md) on some variants at the same time and prints the JSON report.
# Author: Ignacio Rodriguez Caro
# Usage: evals/recipes-report.sh <variant>...   (through make recipes-report)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -gt 0 ] || { echo "usage: evals/recipes-report.sh <variant>..." >&2; exit 64; }
: "${PYTHON_IMAGE:?run through make}" "${REWRITE_PLUGIN:?run through make}"
MIGRA_COMPOSE_PROJECT=migra-recipes
export MIGRA_COMPOSE_PROJECT
# shellcheck source=sandbox/gate-service.sh
. "$repo_root/sandbox/gate-service.sh"

mkdir -p "$repo_root/.data/recipes-only"
run=$(mktemp -d "$repo_root/.data/recipes-only/run-XXXXXX")
trap stop_gate EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM
start_gate >"$run/up.log" 2>&1 || { cat "$run/up.log" >&2; exit 1; }

running=''
for variant; do
    sh "$repo_root/evals/recipes-only.sh" "$variant" "$repo_root/rewrite-worker/golden/$variant/plan.json" \
        "$run/$variant" >&2 &
    running="$running $!"
done
failed=0
for process in $running; do wait "$process" || failed=1; done
[ "$failed" -eq 0 ] || { echo "recipes-report: a variant could not be measured, see $run" >&2; exit 1; }

set -- "$@" --end
while [ "$1" != --end ]; do set -- "$@" "/run/$1"; shift; done
shift
commit=$(git -C "$repo_root" rev-parse --short HEAD 2>/dev/null || echo unknown)
docker run --rm --user "$(id -u):$(id -g)" --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
    -v "$repo_root/evals:/evals:ro" -v "$run:/run:ro" "$PYTHON_IMAGE" python -B /evals/recipes_only.py report \
    ablation="A, recipes only" mode="keyless baseline" set="dev, seed 42: for development, not for publication" \
    date="$(date -u +%Y-%m-%d)" commit="$commit" command="make recipes-report" plugin="$REWRITE_PLUGIN" "$@"
