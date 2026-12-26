#!/usr/bin/env sh
# Runs one command in the sandbox (ADR 0004, ADR 0008, ADR 0009). Every sandbox starts here.
#
#   sandbox/run.sh [--dry-run] [--timeout <seconds>] --step <step-id> <jdk> <workspace-dir> <command...>
#       A step of a migration. Gets a network of its own, where only the Maven gate answers.
#       The workspace must lie in .data/steps/<step-id>/, which the agent cannot write (sandbox/step.sh).
#       The Maven repository starts empty and lives in memory, so no run can poison the next one.
#   sandbox/run.sh [--dry-run] [--timeout <seconds>] <jdk> <workspace-dir> <m2-dir> <command...>
#       Offline, with a copy of a Maven repository.
#
# Refuses any mount that is inside the oracle store or contains it, so hidden oracles never get in.
# The container runs as the calling uid (non-root), so bind-mounted copies stay writable without chown.
# Its stdout and stderr both go to stdout, cut at max_output_bytes.
# Exit status: that of the command, 124 at the time limit, 122 at the disk limit, 64 to 68 when refused.
# Author: Ignacio Rodriguez Caro
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
# Fixed on purpose: no variable can move the store this script protects.
oracle_store=$repo_root/.data/oracle-store
steps_dir=$repo_root/.data/steps
tokens_dir=$repo_root/.data/maven-gate/tokens
max_timeout_seconds=3600
max_output_bytes=10485760
max_workspace_kib=2097152
min_free_kib=2097152

# Prints how to call this script and ends with status 64.
usage() {
    echo "usage: sandbox/run.sh [--dry-run] [--timeout <s>] --step <id> <jdk> <workspace-dir> <command...>" >&2
    echo "       sandbox/run.sh [--dry-run] [--timeout <s>] <jdk> <workspace-dir> <m2-dir> <command...>" >&2
    exit 64
}

dry_run=false step='' timeout_seconds=900
while [ "$#" -gt 0 ]; do
    case "$1" in
        --dry-run) dry_run=true; shift ;;
        --step) [ "$#" -ge 2 ] && [ -n "$2" ] || usage; step=$2; shift 2 ;;
        --timeout) [ "$#" -ge 2 ] || usage; timeout_seconds=$2; shift 2 ;;
        *) break ;;
    esac
done
case "$step" in
    -*|*[!a-z0-9-]*) echo "bad step id: $step" >&2; exit 64 ;;
esac
[ "${#step}" -le 64 ] || { echo "bad step id: longer than 64 characters" >&2; exit 64; }
case "$timeout_seconds" in
    ''|0*|*[!0-9]*|?????*) echo "bad time limit: $timeout_seconds" >&2; exit 64 ;;
esac
[ "$timeout_seconds" -le "$max_timeout_seconds" ] || { echo "bad time limit: over $max_timeout_seconds" >&2; exit 64; }

[ "$#" -ge 3 ] || usage
jdk=$1 workspace=$2 m2=''
shift 2
if [ -z "$step" ]; then
    [ "$#" -ge 2 ] || usage
    m2=$1
    shift
fi
case "$jdk" in
    8|11|17|21|25) ;;
    *) echo "unsupported jdk: $jdk" >&2; exit 64 ;;
esac
[ "$(id -u)" -ne 0 ] || { echo "refused: run as a non-root user, the container runs as the calling uid" >&2; exit 67; }

# Prints the real path of a directory, without symlinks. Ends the script if it is not a directory.
canonical() { (cd "$1" 2>/dev/null && pwd -P) || { echo "not a directory: $1" >&2; exit 65; }; }
mkdir -p "$oracle_store"
# Refuses the workspace and the Maven repository if one of them would show the oracle store, or if the workspace is
# not inside the directory of its step.
check_mounts() {
    store=$(canonical "$oracle_store")
    for dir in "$workspace" ${m2:+"$m2"}; do
        path=$(canonical "$dir")
        # docker --mount takes comma separated options, so these characters could add another source.
        case "$path" in
            *,*|*\"*) echo "refused: $path has a comma or a quote in its name" >&2; exit 66 ;;
        esac
        case "$path/" in
            "$store"/*) echo "refused: $path is inside the oracle store" >&2; exit 66 ;;
        esac
        case "$store/" in
            "$path"/*) echo "refused: $path contains the oracle store" >&2; exit 66 ;;
        esac
    done
    [ -n "$step" ] || return 0
    step_dir=$(canonical "$steps_dir/$step")
    path=$(canonical "$workspace")
    case "$path" in
        "$step_dir"/?*) ;;
        *) echo "refused: the workspace is not in the directory of step $step" >&2; exit 66 ;;
    esac
}
check_mounts
workspace=$(canonical "$workspace")
[ -z "$m2" ] || m2=$(canonical "$m2")

if [ "$dry_run" = true ]; then
    echo "mount $workspace /workspace"
    [ -z "$m2" ] || echo "mount $m2 /m2"
    exit 0
fi

gate=''
if [ -n "$step" ]; then
    gate=$(docker ps -q --filter "label=com.docker.compose.project=${MIGRA_COMPOSE_PROJECT:-migra}" \
        --filter "label=com.docker.compose.service=maven-gate")
    [ -n "$gate" ] || { echo "refused: the Maven gate is not running (run make up)" >&2; exit 68; }
fi

case "$jdk" in
    8) base_image=${MAVEN_JDK8_IMAGE:-} ;;
    11) base_image=${MAVEN_JDK11_IMAGE:-} ;;
    17) base_image=${MAVEN_JDK17_IMAGE:-} ;;
    21) base_image=${MAVEN_JDK21_IMAGE:-} ;;
    25) base_image=${MAVEN_JDK25_IMAGE:-} ;;
esac
[ -n "$base_image" ] || { echo "MAVEN_JDK${jdk}_IMAGE is not set (run through make, which loads versions.env)" >&2; exit 64; }
image="migra-sandbox:jdk${jdk}"
docker build --quiet --build-arg BASE_IMAGE="$base_image" -t "$image" "$repo_root/sandbox" >/dev/null
# Checked again right before the mount, after the slow image build.
check_mounts
[ "$(canonical "$workspace")" = "$workspace" ] && { [ -z "$m2" ] || [ "$(canonical "$m2")" = "$m2" ]; } \
    || { echo "refused: a mount path changed during the run" >&2; exit 66; }

# Prints 32 random hex digits: the name of a container or a token.
random_hex() { od -An -N16 -tx1 /dev/urandom | tr -d ' \n'; }
container="migra-sandbox-$(random_hex)"
network=none
state=$(mktemp -d)
token_file='' run='' watchdog=''
# Runs at every end of this script: stops the container and removes its network, its token and the temporary files.
cleanup() {
    [ -z "$watchdog" ] || kill "$watchdog" 2>/dev/null || true
    # After a signal the container may still be starting, so this tries until the run is over.
    while [ -n "$run" ] && [ ! -e "$state/status" ] && kill -0 "$run" 2>/dev/null; do
        docker kill "$container" >/dev/null 2>&1 || sleep 1
    done
    if [ "$network" != none ]; then
        docker network disconnect -f "$network" "$gate" >/dev/null 2>&1 || true
        docker network rm "$network" >/dev/null 2>&1 || true
    fi
    [ -z "$token_file" ] || rm -f "$token_file"
    rm -rf "$state"
}
trap cleanup EXIT
trap 'exit 130' HUP INT PIPE
trap 'exit 143' TERM

if [ -n "$step" ]; then
    # Internal: no route out. Isolated: the host has no address on it, so no port of the host answers.
    # One network per run: two steps never see each other. Docker before 28 refuses the isolated mode.
    network=$container
    docker network create --internal --ipv6=false --label "migra.step=$step" \
        --opt com.docker.network.bridge.gateway_mode_ipv4=isolated "$network" >/dev/null
    docker network connect --alias maven-gate "$network" "$gate"
    # The gate ties each download to this step through the token. It dies with the run.
    token=$(random_hex)
    mkdir -p "$tokens_dir"
    token_file="$tokens_dir/$token"
    echo "$step" >"$token_file"
    # timeout is process 1, so the container ends by itself if this script is killed.
    set -- --tmpfs /m2:rw,size=512m --env "MIGRA_MAVEN_URL=http://maven-gate:8080/$token" \
        --label "migra.step=$step" "$image" timeout -s KILL "$((timeout_seconds + 30))" "$@"
else
    set -- --mount "type=bind,source=$m2,target=/m2" "$image" "$@"
fi

# Both run in the background, so that a signal or the watchdog can end the wait.
{
    status=0
    docker run --rm \
        --name "$container" \
        --read-only \
        --network "$network" \
        --user "$(id -u):$(id -g)" \
        --cap-drop ALL \
        --security-opt no-new-privileges \
        --pids-limit 512 \
        --memory 2g \
        --memory-swap 2g \
        --cpus 2 \
        --ulimit core=0 \
        --ulimit fsize=1073741824 \
        --log-driver none \
        --tmpfs /tmp:rw,size=256m \
        --env HOME=/tmp \
        --mount "type=bind,source=$workspace,target=/workspace" \
        "$@" 2>&1 || status=$?
    echo "$status" >"$state/status"
} | { head -c "$max_output_bytes"; cat >/dev/null; } &
run=$!

# A check once per second, not a quota: a fast writer can pass the limit before it is stopped.
disk_is_full() {
    [ "$(df -Pk "$workspace" | awk 'NR == 2 { print $4 }')" -ge "$min_free_kib" ] || return 0
    used=$(timeout 20 du -sk "$workspace" | cut -f1)
    # A tree that cannot be measured counts as full.
    [ "${used:-$((max_workspace_kib + 1))}" -gt "$max_workspace_kib" ]
}
(
    deadline=$(($(date +%s) + timeout_seconds))
    limit=''
    while [ -z "$limit" ]; do
        sleep 1
        if [ "$(date +%s)" -ge "$deadline" ]; then limit=time; elif disk_is_full; then limit=disk; fi
    done
    : >"$state/$limit"
    # Until it works: at the limit the container may still be starting.
    until docker kill "$container" >/dev/null 2>&1 || ! kill -0 "$run" 2>/dev/null; do sleep 1; done
) </dev/null >/dev/null 2>&1 &
watchdog=$!

wait "$run" || true
if [ -e "$state/time" ]; then
    echo "stopped: the command ran for more than $timeout_seconds seconds" >&2
    exit 124
elif [ -e "$state/disk" ]; then
    echo "stopped: the workspace is over $max_workspace_kib KiB, or the disk has under $min_free_kib KiB left" >&2
    exit 122
fi
exit "$(cat "$state/status")"
