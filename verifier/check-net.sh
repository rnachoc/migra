#!/usr/bin/env sh
# Compares the build of a step with the legacy application and prints the facts of the safety net (ADR 0017):
#   1. the same requests get the same answers
#   2. the characterization tests of the legacy application pass on the new code
#   3. the libraries bring no advisory that the legacy application does not have
#   4. the reads are not slower
# A check that could not be done prints no fact, and the gate then gives the step to a person.
# Author: Ignacio Rodriguez Caro
# Usage: verifier/check-net.sh <step-id> <target> <java> <attempt>
#   Needs verifier/record-net.sh <target> and a build in .data/steps/<step-id>/runs/build.
#   Everything that it measured goes to .data/steps/<step-id>/net/<attempt>, and net.json has the summary. The
#   differences also go to task/task.json, for the agent of the next attempt.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 4 ] || { sed -n 's/^# Usage/usage/p' "$0" >&2; exit 64; }
step=$1 target=$2 java=$3 attempt=$4
case "$step$target" in ''|*[!a-z0-9-]*) echo "bad name: $step $target" >&2; exit 64 ;; esac
case "$java" in 8|11|17|21|25) ;; *) echo "bad java: $java" >&2; exit 64 ;; esac
case "$attempt" in ''|*[!0-9]*) echo "bad attempt: $attempt" >&2; exit 64 ;; esac
: "${PYTHON_IMAGE:?run through make}"
data=$repo_root/.data
step_dir=$data/steps/$step
build=$step_dir/runs/build
net=$step_dir/net/$attempt
answers=$data/replay/$target/$step-$attempt
image=$(eval "echo \"\${MAVEN_JDK${java}_IMAGE}\"")
[ -d "$build" ] || { echo "net: there is no build in step $step" >&2; exit 65; }
[ "$(cat "$data/net/$target/code.sha256" 2>/dev/null || echo incomplete)" != incomplete ] \
    || { echo "net: no safety net for $target (verifier/record-net.sh)" >&2; exit 65; }
# shellcheck source=rewrite-worker/lib/recipe-tools.sh
. "$repo_root/rewrite-worker/lib/recipe-tools.sh"
# shellcheck source=rewrite-worker/lib/advisories.sh
. "$repo_root/rewrite-worker/lib/advisories.sh"
# shellcheck source=targets/lib/brisa-stack.sh
. "$repo_root/targets/lib/brisa-stack.sh"

# The results of another check must never count for this one.
mkdir -p "$step_dir/net"
mkdir "$net" || { echo "net: attempt $attempt of step $step was checked already" >&2; exit 65; }
mkdir "$net/tests" "$net/osv-new" "$net/osv-legacy"

# Compares the answers. Status 1 only means that there are differences.
answers() {
    status=0
    APP_IMAGE=$image sh "$repo_root/verifier/replay.sh" compare "$target" "$step-$attempt" "$build" || status=$?
    [ "$status" -le 1 ] || return "$status"
    cp "$answers/report.json" "$net/answers.json"
}

# Runs the characterization tests on the new classes, in the sandbox and without network.
tests() {
    kept=$data/characterization/$target/src/characterization/java
    work=$net/tests
    mkdir -p "$work/app" "$work/lib" "$work/support" "$work/empty-m2"
    cp -R "$repo_root/observer/target/tools" "$work/tools"
    cp "$repo_root/observer/target/observer.jar" "$repo_root/verifier/characterize-steps.sh" "$work/"
    for module in "$build"/*/target/classes; do
        name=$(basename "${module%/target/classes}")
        mkdir "$work/app/$name"
        cp -R "$module" "$work/app/$name/classes"
    done
    for library in "$build"/target/test-lib/*.jar; do
        # The jar of a module has the same classes as its directory, so it stays out.
        name=$(basename "$library")
        [ -d "$work/app/${name%-*-SNAPSHOT.jar}" ] || cp "$library" "$work/lib/"
    done
    helper=io/github/rnachoc/migra/observer/Observed.java
    mkdir -p "$work/support/${helper%/*}"
    cp -R "$kept" "$work/kept"
    mv "$work/kept/$helper" "$work/support/$helper"
    (cd "$work" && find kept -name '*Test.java' | sort >sources.txt)
    names "$work/sources.txt" >"$work/kept.names"
    jvm_args=$(read_env "$data/targets/$target/env/app.env" JVM_ARGS)
    check_jvm_args "$jvm_args"
    in_sandbox compile sources.txt compiled
    names "$work/sources.txt" >"$work/compiled.names"
    in_sandbox run compiled.names compiled run.tsv 1
    cp "$data/characterization/$target/report.json" "$net/mutation.json"
}
# names <list>: turns the paths of some sources into the names of their classes.
names() { sed 's|^kept/||; s|\.java$||; s|/|.|g' "$1"; }
# in_sandbox <arguments...>: runs one part of characterize-steps.sh on the JDK of the new version.
in_sandbox() {
    sh "$repo_root/sandbox/run.sh" --timeout 1200 "$java" "$work" "$work/empty-m2" \
        env PACKAGE=any JVM_ARGS="$jvm_args" sh /workspace/characterize-steps.sh "$@"
}

# Lists the known vulnerabilities of both versions with the same database.
libraries() {
    [ -f "$(osv_database)" ] || { echo "net: no advisory database (run make osv-database)"; return 1; }
    worker -v "$build:/workspace:ro" -v "$net/osv-new:/out" -- packages /workspace /out/osv-scanner.json
    cp "$data/net/$target/packages.json" "$net/osv-legacy/osv-scanner.json"
    scan_advisories "$net/osv-new" "$net/osv-new/report.json"
    scan_advisories "$net/osv-legacy" "$net/osv-legacy/report.json"
}

# Measures the reads. It runs alone, because other work on the machine would count.
latency() {
    APP_IMAGE=$image sh "$repo_root/verifier/replay.sh" latency "$target" "$step-$attempt" "$build"
    cp "$answers/latency-legacy.json" "$answers/latency-new.json" "$net/"
}

# check <name>: runs one check with its own log. A check that fails must not stop the others.
check() {
    # A function whose status is tested ignores set -e, so it runs in a shell of its own.
    (set -eu; "$1") >"$net/$1.log" 2>&1 &
    wait $! || echo "net: the check of $1 could not be done, see $net/$1.log" >&2
}
check answers & one=$!
check tests & two=$!
check libraries & three=$!
wait "$one" "$two" "$three"
check latency

docker run --rm --network none --read-only --user "$(id -u):$(id -g)" --cap-drop ALL --security-opt no-new-privileges \
    -v "$repo_root/verifier/scripts/net_facts.py:/net_facts.py:ro" -v "$net:/net" -v "$step_dir/task:/task" \
    "$PYTHON_IMAGE" python -I -B /net_facts.py /net /task/task.json
