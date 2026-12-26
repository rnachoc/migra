#!/usr/bin/env sh
# Records the HTTP traffic of a generated legacy application and compares another version with it (ADR 0012).
# Every run starts with a new database, so that each one sees the same data.
# Author: Ignacio Rodriguez Caro
# Usage: verifier/replay.sh record <variant>
#            Explores the application, replays the scenario three times, and writes the baseline to
#            .data/replay/<variant>/. Needs targets/build.sh <variant> before, and make verifier.
#        verifier/replay.sh compare <variant> <name> <app-dir> [JVM flags] [overrides-dir]
#            Replays the scenario against another build and writes .data/replay/<variant>/<name>/report.json.
#            Status 0: same answers. 1: differences. 2 or more: the comparison could not be done.
#        verifier/replay.sh latency <variant> <name> <app-dir>
#            Measures both versions at the same time, so that a busy machine is as busy for one as for the other.
#            Writes latency-legacy.json and latency-new.json to .data/replay/<variant>/<name>/.
#        APP_IMAGE is the image with the JDK of the new version, JDK 8 by default.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
usage() { echo "usage: verifier/replay.sh record <variant> | compare <variant> <name> <app-dir> [flags] [overrides] |" \
    "latency <variant> <name> <app-dir>" >&2; exit 64; }
[ "$#" -ge 2 ] || usage
command=$1 variant=$2
case "$variant" in ''|*[!a-z0-9-]*) echo "bad variant name: $variant" >&2; exit 64 ;; esac
data=$repo_root/.data
env_dir=$data/targets/$variant/env
output=$data/replay/$variant
scenario=$repo_root/targets/replay/brisa
jar=$repo_root/verifier/target/verifier-app.jar
: "${MAVEN_JDK8_IMAGE:?run through make}" "${MAVEN_JDK25_IMAGE:?}" "${POSTGRES_IMAGE:?}"
[ -f "$jar" ] || { echo "the verifier is not built (run make verifier)" >&2; exit 65; }
# shellcheck source=targets/lib/brisa-stack.sh
. "$repo_root/targets/lib/brisa-stack.sh"

legacy=$data/build/$variant/app
# The users come from the legacy application, always. A new version that changes a password breaks its clients.
users=$legacy/$(read_env "$env_dir/app.env" WEB_MODULE)/src/main/resources/users.properties
[ -f "$users" ] || { echo "no build for $variant: run targets/build.sh $variant first" >&2; exit 65; }

# verifier <network> <arguments...>: runs one command of the verifier. It only sees the output directory, the scenario
# and the legacy application, and it only reaches the given network.
verifier() {
    network=$1
    shift
    docker run --rm --network "$network" --user "$(id -u):$(id -g)" --read-only --cap-drop ALL \
        --security-opt no-new-privileges --pids-limit 512 --memory 1g --tmpfs /tmp:rw,size=64m \
        -v "$jar:/verifier.jar:ro" -v "$scenario:/scenario:ro" -v "$legacy:/app:ro" \
        -v "$users:/users.properties:ro" -v "$output:/out" \
        --entrypoint java "$MAVEN_JDK25_IMAGE" -jar /verifier.jar "$@"
}

# with_stack <run-id> <app-dir> <flags> <overrides> <verifier arguments...>: starts the application, runs one command
# against it, and removes everything again.
with_stack() {
    run=$1 app=$2 flags=$3 files=$4
    shift 4
    status=0
    start_stack "$run" "$app" "$env_dir" "$flags" "$files" && verifier "$run" "$@" \
        --users /users.properties --base-url http://app:8080 --ready /health || status=$?
    [ "$status" -eq 0 ] || docker logs "$run-app" 2>&1 | tail -20
    stop_stack "$run"
    return "$status"
}

prefix=migra-replay-$$
trap 'for n in 0 1 2 3; do stop_stack "$prefix-$n"; done' EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

record() {
    rm -rf "$output"
    mkdir -p "$output"
    classes=$(cd "$legacy" && find . -path '*/target/classes' -type d | sed 's|^\.|/app|' | sort | paste -sd, -)
    with_stack "$prefix-0" "$legacy" "" "$env_dir" explore --classes "$classes" --requests /scenario/requests.yaml \
        --recording /out/recording.jsonl --coverage /out/coverage.json || exit 2
    replays=''
    for n in 1 2 3; do
        with_stack "$prefix-$n" "$legacy" "" "$env_dir" replay --recording /out/recording.jsonl \
            --out "/out/replay-$n.jsonl" >"$output/replay-$n.log" 2>&1 &
        replays="$replays $!"
    done
    failed=0
    for replay in $replays; do wait "$replay" || failed=1; done
    [ "$failed" -eq 0 ] || { cat "$output"/replay-*.log >&2; exit 2; }
    verifier none baseline --recording /out/recording.jsonl --rules /scenario/rules.yaml \
        --replays /out/replay-1.jsonl,/out/replay-2.jsonl,/out/replay-3.jsonl --out /out/baseline.jsonl
}

compare() {
    [ "$#" -ge 2 ] || usage
    name=$1
    # A name that is not a directory would become an empty volume, and the comparison would use the wrong application.
    app=$(cd "$2" && pwd) || exit 64
    overrides=$(cd "${4:-$env_dir}" && pwd) || exit 64
    case "$name" in ''|*[!a-z0-9-]*) echo "bad name: $name" >&2; exit 64 ;; esac
    [ -f "$output/baseline.jsonl" ] || { echo "no baseline: run verifier/replay.sh record $variant" >&2; exit 65; }
    mkdir -p "$output/$name"
    # A comparison that fails must not leave the report of an earlier one.
    rm -f "$output/$name/replay.jsonl" "$output/$name/report.json"
    with_stack "$prefix-0" "$app" "${3:-}" "$overrides" replay --recording /out/baseline.jsonl \
        --out "/out/$name/replay.jsonl" || exit 2
    verifier none compare --baseline /out/baseline.jsonl --replay "/out/$name/replay.jsonl" \
        --rules /scenario/rules.yaml --out "/out/$name/report.json"
}

latency() {
    [ "$#" -eq 2 ] || usage
    name=$1
    app=$(cd "$2" && pwd) || exit 64
    case "$name" in ''|*[!a-z0-9-]*) echo "bad name: $name" >&2; exit 64 ;; esac
    [ -f "$output/baseline.jsonl" ] || { echo "no baseline: run verifier/replay.sh record $variant" >&2; exit 65; }
    mkdir -p "$output/$name"
    (APP_IMAGE='' with_stack "$prefix-0" "$legacy" "" "$env_dir" latency --recording /out/baseline.jsonl \
        --out "/out/$name/latency-legacy.json") & before=$!
    with_stack "$prefix-1" "$app" "" "$env_dir" latency --recording /out/baseline.jsonl \
        --out "/out/$name/latency-new.json" || { wait "$before" || true; exit 2; }
    wait "$before" || exit 2
}

shift 2
case "$command" in
    record) record ;;
    compare) compare "$@" ;;
    latency) latency "$@" ;;
    *) usage ;;
esac
