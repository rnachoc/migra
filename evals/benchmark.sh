#!/usr/bin/env sh
# The whole benchmark of docs/EVALS.md: ablations A, B and C on the eval set, A and B on the open source targets, and the
# mutation score of the safety nets. Then it compares the numbers with the reports in the repository.
# A part that ended is not repeated: its report is in .data/benchmark/<commit>. So a benchmark that stopped can go on.
# With MIGRA_MODEL it only runs the parts in which an agent works, and keeps their reports apart in
# evals/reports/<model>. A model does not answer twice in the same way, so there is nothing to compare them with
# (docs/REAL-MODEL.md).
# Author: Ignacio Rodriguez Caro
# Usage: evals/benchmark.sh   (through make eval, some hours)
#   EVAL_VARIANTS and EVAL_OPEN_SOURCE are the targets. An empty EVAL_OPEN_SOURCE is none.
#   ACCEPT=yes takes the new reports instead of comparing them.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
variants=${EVAL_VARIANTS:-eval-0 eval-1 eval-2}
open_source=${EVAL_OPEN_SOURCE-petclinic jpetstore}
# shellcheck source=evals/lib/report.sh
. "$repo_root/evals/lib/report.sh"
[ -f "$repo_root/core/target/migra-core-0.0.1-SNAPSHOT.jar" ] || { echo "core is not built (run make test-core)" >&2; exit 65; }
commit=$(git -C "$repo_root" rev-parse --short HEAD)
[ -z "$(git -C "$repo_root" status --porcelain)" ] || { echo "the benchmark needs a clean working copy" >&2; exit 65; }
model=${MIGRA_MODEL:-}
case "$model" in -*|.*|*[!A-Za-z0-9.-]*) echo "bad name of a model: $model" >&2; exit 64 ;; esac
results=$repo_root/.data/benchmark/$commit${model:+-$model}
reports=$repo_root/evals/reports${model:+/$model}
mkdir -p "$results/logs" "$reports"
EVALS_COMMAND="make eval"
export EVALS_COMMAND

# part <name> <command...>: runs one part, unless its report is there. Its output is the report.
part() {
    part_name=$1
    shift
    [ ! -f "$results/$part_name.json" ] || { echo "benchmark: $part_name is there already"; return 0; }
    part_start=$(date +%s)
    "$@" >"$results/logs/$part_name.json" 2>"$results/logs/$part_name.log" \
        || { tail -30 "$results/logs/$part_name.log" >&2; echo "benchmark: $part_name failed" >&2; return 1; }
    mv "$results/logs/$part_name.json" "$results/$part_name.json"
    echo "benchmark: $part_name is ready, $(($(date +%s) - part_start)) s"
}

# mutation_scores: the scores that the safety nets have already.
mutation_scores() {
    # shellcheck disable=SC2086
    print_report mutation_score "$repo_root/.data/characterization" "none, the safety net alone" "keyless baseline" \
        "$EVALS_COMMAND" $variants
}

# The names of targets have no spaces, so the lists stay unquoted on purpose.
# shellcheck disable=SC2086
{
    for target in $variants $open_source; do
        sh "$repo_root/targets/build.sh" "$target" >"$results/logs/build-$target.log" 2>&1 \
            || { tail -20 "$results/logs/build-$target.log" >&2; exit 1; }
    done
    for target in $variants; do sh "$repo_root/verifier/record-net.sh" "$target"; done
    if [ -z "$model" ]; then
        part mutation-score-eval mutation_scores
        part recipes-only-eval sh "$repo_root/evals/recipes-report.sh" $variants
        [ -z "$open_source" ] || part recipes-only-open-source sh "$repo_root/evals/recipes-report.sh" $open_source
    fi
    part agent-alone-eval env AGENT_ATTEMPTS=2 sh "$repo_root/evals/recipes-report.sh" $variants
    [ -z "$open_source" ] || part agent-alone-open-source env AGENT_ATTEMPTS=2 sh "$repo_root/evals/recipes-report.sh" $open_source
    part full-run-eval env FULL_RUN_DIR="$results/full-run" sh "$repo_root/evals/full-run-report.sh" $variants
}

if [ -n "$model" ] || [ "${ACCEPT:-}" = yes ]; then
    cp "$results"/*.json "$reports/"
    echo "benchmark: the new reports are in ${reports#"$repo_root/"}, read the diff before you commit them"
    exit 0
fi
docker run --rm --user "$(id -u):$(id -g)" --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
    -v "$repo_root/evals:/evals:ro" -v "$results:/new:ro" "$PYTHON_IMAGE" python -B /evals/compare.py /evals/reports /new
