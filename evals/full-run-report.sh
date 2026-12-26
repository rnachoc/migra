#!/usr/bin/env sh
# Lets Migra work on some variants, one after the other, and prints the JSON report (docs/EVALS.md).
# Author: Ignacio Rodriguez Caro
# Usage: evals/full-run-report.sh <variant>...   (through make keyless-run)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -gt 0 ] || { echo "usage: evals/full-run-report.sh <variant>..." >&2; exit 64; }
: "${PYTHON_IMAGE:?run through make}" "${REWRITE_PLUGIN:?run through make}"
run=$(mktemp -d "$repo_root/.data/keyless-run/run-XXXXXX")
for variant; do
    sh "$repo_root/evals/full-run.sh" "$variant" "$repo_root/rewrite-worker/golden/$variant/plan.json" "$run/$variant" >&2
done

set -- "$@" --end
while [ "$1" != --end ]; do set -- "$@" "/run/$1"; shift; done
shift
mode="keyless baseline"
[ -z "${MIGRA_MODEL:-}" ] || mode="measured with $MIGRA_MODEL on $(date -u +%Y-%m-%d)"
commit=$(git -C "$repo_root" rev-parse --short HEAD 2>/dev/null || echo unknown)
docker run --rm --user "$(id -u):$(id -g)" --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
    -v "$repo_root/evals:/evals:ro" -v "$run:/run:ro" "$PYTHON_IMAGE" python -B /evals/full_run.py \
    ablation="C, without the replay and the characterization tests in the gate" mode="$mode" \
    set="dev, seed 42: for development, not for publication" date="$(date -u +%Y-%m-%d)" commit="$commit" \
    command="make keyless-run" plugin="$REWRITE_PLUGIN" "$@"
