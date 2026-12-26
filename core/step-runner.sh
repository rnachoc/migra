#!/usr/bin/env sh
# Works on the code for core (ADR 0015). Core has no access to Docker: it writes a request into a directory, and this
# script on the host checks it, runs the recipes and the build in sandboxes and writes back the facts.
#   <jobs-dir>/in/<name>.req       the request of core: run, target, step, attempt, base, java_before, java_after
#   <jobs-dir>/out/<name>.facts    the answer: one "name number" per line, written last. Empty if something went wrong
#   <jobs-dir>/in/<run>_<step>_pr.req   a step that passed the gate: run, target, step, attempt, base, warnings. The
#                                  answer has the number of its pull request
#   .data/runs/<run>/<step>        the code after each step, where the next step starts
# It works on one request at a time, because a build takes most of a small machine.
# Author: Ignacio Rodriguez Caro
# Usage: core/step-runner.sh <jobs-dir>
#   Needs targets/build.sh and verifier/record-net.sh for each application, the Maven gate and the git host of
#   forge/lib/forge.sh.
set -eu
export LC_ALL=C

repo_root=$(cd "$(dirname "$0")/.." && pwd)
jobs=${1:?usage: core/step-runner.sh <jobs-dir>}
in=$jobs/in out=$jobs/out working=$jobs/working
mkdir -p "$in" "$out" "$working"
running=''
trap '[ -z "$running" ] || { kill "$running" 2>/dev/null; wait "$running" || true; }; exit 143' HUP INT TERM

# field <name>: reads one line of the request that is being checked.
field() { sed -n "s/^$1=//p" "$request"; }

# is <value> <pattern>: says if a whole value matches an extended regular expression.
is() { [ "$(printf '%s' "$1" | wc -l)" -eq 0 ] && printf '%s\n' "$1" | grep -qxE -e "$2"; }

# valid <lines>: reads what every request has and checks every value, because they become parts of paths and commands.
valid() {
    [ -f "$request" ] && [ ! -L "$request" ] && [ "$(wc -c <"$request")" -le 1024 ] || return 1
    [ "$(wc -l <"$request")" -eq "$1" ] || return 1
    run=$(field run) target=$(field target) step=$(field step) attempt=$(field attempt) base=$(field base)
    # Names of step directories have no dots.
    id=r-$run-$(printf %s "$step" | tr . -)
    is "$run" '[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}' && is "$target" '[a-z0-9][a-z0-9-]{0,40}' \
        && is "$step" '[a-z][a-z0-9.-]{0,20}' && is "$attempt" '[1-9][0-9]?' && is "$base" '-|[a-z][a-z0-9.-]{0,20}'
}
# valid_attempt, valid_publication: check a whole request of each kind.
valid_attempt() {
    valid 7 || return 1
    java_before=$(field java_before) java_after=$(field java_after)
    is "$java_before" '8|11|17|21|25' && is "$java_after" '8|11|17|21|25'
}
valid_publication() { valid 6 && is "$(field warnings)" '-|[a-z][a-z,-]{0,400}'; }

# work: one attempt. Prints the facts.
work() {
    run_dir=$repo_root/.data/runs/$run
    if [ "$attempt" -eq 1 ]; then
        # The step before this one has its result, so its builds can go.
        for old in "$repo_root/.data/steps/r-$run-"*; do
            [ ! -d "$old" ] || sh "$repo_root/sandbox/step.sh" remove "$(basename "$old")"
        done
        if [ "$base" = - ]; then source=$repo_root/.data/targets/$target/app; else source=$run_dir/$base; fi
        sh "$repo_root/sandbox/step.sh" create "$id" "$java_after" "$source" >&2
    fi
    sh "$repo_root/verifier/measure-step.sh" "$id" "$step" "$java_before" "$java_after" "$attempt" \
        "$repo_root/.data/build/$target/app" "$target"
    # For a person who looks at the attempt in the console. The gate does not need it.
    docker run --rm --network none --read-only --user "$(id -u):$(id -g)" --cap-drop ALL \
        --security-opt no-new-privileges -v "$repo_root/core/evidence/evidence.py:/evidence.py:ro" \
        -v "$repo_root/.data/steps/$id:/step:ro" "$PYTHON_IMAGE" python -I -B /evidence.py /step "$attempt" \
        >"$out/$name.part" && mv "$out/$name.part" "$out/$name.json" \
        || echo "step runner: no evidence for the console" >&2
    mkdir -p "$run_dir"
    rm -rf "${run_dir:?}/$step"
    cp -R "$repo_root/.data/steps/$id/workspace" "$run_dir/$step"
    # The benchmark looks later at what the recipes alone did (evals/full-run.sh).
    [ -z "${MIGRA_FIRST_ATTEMPTS:-}" ] || [ "$attempt" -ne 1 ] || cp -R "$run_dir/$step" "$MIGRA_FIRST_ATTEMPTS/$step"
}

# publish: opens the pull request of a step. Prints its number.
publish() {
    number=$(sh "$repo_root/forge/publish.sh" "$repo_root/.data/steps/$id" "$repo_root/.data/runs/$run/$step" \
        "$out/${run}_${step}_$attempt.facts" "$request")
    is "$number" '[1-9][0-9]{0,8}' || return 1
    echo "pull_request.number $number"
}

# handle <name>: takes a request, works on it and answers.
handle() {
    name=$1 request=$working/$1.req
    [ -e "$request" ] || mv "$in/$name.req" "$request"
    job=''
    case "$name" in
        *_pr) valid_publication && job=publish ;;
        *) valid_attempt && job=work ;;
    esac || true
    if [ -n "$job" ]; then
        echo "step runner: $target $step, attempt $attempt, $job"
        # In the background, so that a signal reaches this script while a build runs.
        "$job" >"$out/$name.tmp" 2>"$out/$name.log" </dev/null &
        running=$!
        # Half of the facts are not an answer. The gate then sees none, and a person gets the step.
        wait "$running" || { echo "step runner: failed, see $out/$name.log" >&2; : >"$out/$name.tmp"; }
        running=''
    else
        echo "step runner: refused a request" >&2
        : >"$out/$name.tmp"
    fi
    mv "$out/$name.tmp" "$out/$name.facts"
    rm -f "$request"
}

# What was not finished when this script stopped comes first. Its step directory may be half done.
for left in "$working"/*.req; do
    [ -e "$left" ] || continue
    mv "$left" "$in/"
done
while :; do
    for waiting in "$in"/*.req; do
        [ -e "$waiting" ] || continue
        name=$(basename "$waiting" .req)
        if is "$name" '[0-9a-f-]{36}_[a-z][a-z0-9.-]{0,20}_([1-9][0-9]?|pr)'; then handle "$name"; else rm -f "$waiting"; fi
    done
    sleep 1
done
