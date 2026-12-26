# Prints the JSON reports of the evals. To be sourced, not run. The script that sources it sets repo_root.
# Author: Ignacio Rodriguez Caro
# shellcheck shell=sh

# plan_of <target>: prints the plan of a target. The dev variants and the open source targets have a golden one. The one of
# an eval variant comes from its safety net (verifier/record-net.sh), because nobody looks at it before the benchmark.
plan_of() {
    if [ -f "${repo_root:?}/rewrite-worker/golden/$1/plan.json" ]; then echo "$repo_root/rewrite-worker/golden/$1/plan.json"
    else echo "$repo_root/.data/net/$1/plan.json"; fi
}

# set_of <target>: prints what docs/EVALS.md says about the set of a target.
set_of() {
    case "$1" in
        dev-*) echo "dev, seed 42: for development, not for publication" ;;
        eval-*) echo "eval, seed 1337" ;;
        *) echo "open source: no oracles, only their own tests" ;;
    esac
}

# print_report <module> <results-dir> <ablation> <mode> <command> <target>...: runs one of the modules of evals over the
# results of some targets, which are directories with their names.
print_report() {
    report_module=$1 report_results=$2 report_ablation=$3 report_mode=$4 report_command=$5
    shift 5
    report_set=$(set_of "$1")
    set -- "$@" --end
    while [ "$1" != --end ]; do set -- "$@" "/run/$1"; shift; done
    shift
    docker run --rm --user "$(id -u):$(id -g)" --network none --read-only --cap-drop ALL \
        --security-opt no-new-privileges -v "$repo_root/evals:/evals:ro" -v "$report_results:/run:ro" \
        "${PYTHON_IMAGE:?run through make}" python -B "/evals/$report_module.py" \
        ablation="$report_ablation" mode="$report_mode" set="$report_set" date="$(date -u +%Y-%m-%d)" \
        commit="$(git -C "$repo_root" rev-parse --short HEAD 2>/dev/null || echo unknown)" \
        command="$report_command" plugin="${REWRITE_PLUGIN:?run through make}" "$@"
}

# mode_of_agent: prints the mode of a run with an agent (docs/EVALS.md, reporting rules).
mode_of_agent() {
    if [ -z "${MIGRA_MODEL:-}" ]; then echo "keyless baseline"
    else echo "measured with $MIGRA_MODEL on $(date -u +%Y-%m-%d)"; fi
}
