#!/usr/bin/env sh
# Runs the build requests of the tool server in the sandbox (ADR 0010). Started by sandbox/tool-server.sh.
# The tool server has no access to Docker. It can only ask for one of the two commands below, with a test filter.
#   .data/steps/<step-id>/jobs/in/<n>.req     two lines: kind=run_build|run_tests, filter=<names or empty>
#   .data/steps/<step-id>/jobs/out/<n>.log    what the run printed
#   .data/steps/<step-id>/jobs/out/<n>.exit   "<exit status> <seconds>", written last. 70 is a refused request.
# Author: Ignacio Rodriguez Caro
# Usage: sandbox/job-runner.sh <step-id>
set -eu
export LC_ALL=C

repo_root=$(cd "$(dirname "$0")/.." && pwd)
step=${1:?usage: sandbox/job-runner.sh <step-id>}
step_dir=$repo_root/.data/steps/$step
in=$step_dir/jobs/in out=$step_dir/jobs/out runs=$step_dir/runs
timeout_seconds=${MIGRA_BUILD_TIMEOUT:-900}
kept_runs=2
jdk=$(cat "$step_dir/jdk")

run=''
trap '[ -z "$run" ] || { kill "$run" 2>/dev/null; wait "$run"; }; exit 143' HUP INT TERM

# answer <number> <exit status> <seconds>: writes the result. The move makes it appear at once and complete.
answer() {
    printf '%s %s\n' "$2" "$3" >"$out/$1.tmp"
    mv "$out/$1.tmp" "$out/$1.exit"
}

# remove_run <number>: deletes the workspace copy of a run, if there is one.
remove_run() {
    [ -d "$runs/$1" ] || return 0
    # A test can leave directories without permissions.
    chmod -R u+rwX "$runs/$1" 2>/dev/null || true
    rm -rf "${runs:?}/${1:?}"
}

# handle <number>: takes one request, checks every byte of it, runs the build and writes the answer.
handle() {
    number=$1
    # A number is taken while one of its files is there. The request goes away now, and the answer comes much later.
    : >"$out/$number.log"
    # Out of the reach of the tool server first, then checked. Only one runner can win this move.
    claimed=$step_dir/request
    mv "$in/$number.req" "$claimed" 2>/dev/null || return 0
    kind='' filter='' extra=x
    if [ -f "$claimed" ] && [ ! -L "$claimed" ] && [ "$(wc -c <"$claimed")" -le 1024 ]; then
        { IFS= read -r kind && IFS= read -r filter && ! IFS= read -r extra; } <"$claimed" || true
    fi
    rm -f "${step_dir:?}/request"
    case "$filter" in
        filter=|filter=[A-Za-z0-9_\$*]*) ;;
        *) kind=refused ;;
    esac
    filter=${filter#filter=}
    case "$filter" in
        *[!A-Za-z0-9_.\$*#+,]*) kind=refused ;;
    esac
    [ -z "$extra" ] && [ ! -e "$out/$number.exit" ] || kind=refused
    # Surefire has had both names for "a module without a matching test is fine".
    case "$kind" in
        kind=run_build) set -- mvn test-compile ;;
        kind=run_tests) set -- mvn --fail-at-end test ${filter:+"-Dtest=$filter" -DfailIfNoTests=false \
            -Dsurefire.failIfNoSpecifiedTests=false} ;;
        *) echo "job runner: refused request $number" >&2; answer "$number" 70 0; return 0 ;;
    esac

    remove_run "$((number - kept_runs))"
    rm -f "${out:?}/$((number - kept_runs)).log"
    remove_run "$number"
    mkdir "$runs/$number"
    # The build gets a copy, so nothing it writes comes back to the workspace.
    cp -RP "$step_dir/workspace" "$runs/$number/workspace"
    started=$(date +%s)
    status=0
    sh "$repo_root/sandbox/run.sh" --timeout "$timeout_seconds" --step "$step" "$jdk" "$runs/$number/workspace" "$@" \
        </dev/null >"$out/$number.log" 2>&1 &
    run=$!
    wait "$run" || status=$?
    run=''
    answer "$number" "$status" "$(($(date +%s) - started))"
}

while kill -0 "$PPID" 2>/dev/null; do
    for request in "$in"/*.req; do
        number=$(basename "$request" .req)
        case "$number" in
            0*|*[!0-9]*|??????????*) ;;
            *) handle "$number" ;;
        esac
    done
    sleep 0.2
done
