#!/usr/bin/env sh
# Lets Migra work on some variants, one after the other, and prints the JSON report (docs/EVALS.md).
# Author: Ignacio Rodriguez Caro
# Usage: evals/full-run-report.sh <variant>...   (through make keyless-run or make eval, variants of one set)
#   EVALS_COMMAND is the command that the report names, "make keyless-run" by default. FULL_RUN_DIR keeps the results of
#   the variants, and one that is there already does not run again. By default it is a new directory.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -gt 0 ] || { echo "usage: evals/full-run-report.sh <variant>..." >&2; exit 64; }
# shellcheck source=evals/lib/report.sh
. "$repo_root/evals/lib/report.sh"
mkdir -p "${FULL_RUN_DIR:-$repo_root/.data/keyless-run}"
run=${FULL_RUN_DIR:-$(mktemp -d "$repo_root/.data/keyless-run/run-XXXXXX")}
for variant; do
    [ ! -d "$run/$variant" ] || { echo "the run of $variant is there already" >&2; continue; }
    sh "$repo_root/verifier/record-net.sh" "$variant" >&2
    sh "$repo_root/evals/full-run.sh" "$variant" "$(plan_of "$variant")" "$run/$variant.$$" >&2
    mv "$run/$variant.$$" "$run/$variant"
done
print_report full_run "$run" "C, full Migra" "$(mode_of_agent)" "${EVALS_COMMAND:-make keyless-run}" "$@"
