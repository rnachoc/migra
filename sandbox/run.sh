#!/usr/bin/env sh
# Runs one command in the sandbox (ADR 0004, ADR 0008) with the restrictions of sandbox/smoke-test.sh.
# Only two host paths are mounted: the workspace and a Maven repository copy. The script refuses any
# path that is inside the oracle store or contains it, so hidden oracles can never be mounted.
# Usage: sandbox/run.sh [--dry-run] <jdk> <workspace-dir> <m2-dir> <command...>
# The container runs as the calling uid (non-root), so bind-mounted copies stay writable without chown.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
# Fixed on purpose: no variable can move the store this script protects.
oracle_store=$repo_root/.data/oracle-store
dry_run=false
if [ "${1:-}" = "--dry-run" ]; then dry_run=true; shift; fi
[ "$#" -ge 4 ] || { echo "usage: sandbox/run.sh [--dry-run] <jdk> <workspace-dir> <m2-dir> <command...>" >&2; exit 64; }
jdk=$1 workspace=$2 m2=$3
shift 3
case "$jdk" in
    8|11|17|21|25) ;;
    *) echo "unsupported jdk: $jdk" >&2; exit 64 ;;
esac
[ "$(id -u)" -ne 0 ] || { echo "refused: run as a non-root user, the container runs as the calling uid" >&2; exit 67; }

canonical() { (cd "$1" 2>/dev/null && pwd -P) || { echo "not a directory: $1" >&2; exit 65; }; }
mkdir -p "$oracle_store"
check_mounts() {
    store=$(canonical "$oracle_store")
    for dir in "$workspace" "$m2"; do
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
}
check_mounts
workspace=$(canonical "$workspace")
m2=$(canonical "$m2")

if [ "$dry_run" = true ]; then
    echo "mount $workspace /workspace"
    echo "mount $m2 /m2"
    exit 0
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
# Checked again right before the mount, after the slow image build. The window that is left between
# this check and docker run is a limitation recorded in ADR 0008.
check_mounts
[ "$(canonical "$workspace")" = "$workspace" ] && [ "$(canonical "$m2")" = "$m2" ] \
    || { echo "refused: a mount path changed during the run" >&2; exit 66; }

exec docker run --rm \
    --read-only \
    --network none \
    --user "$(id -u):$(id -g)" \
    --cap-drop ALL \
    --security-opt no-new-privileges \
    --pids-limit 512 \
    --memory 2g \
    --cpus 2 \
    --tmpfs /tmp:rw,size=256m \
    -e HOME=/tmp \
    --mount "type=bind,source=$workspace,target=/workspace" \
    --mount "type=bind,source=$m2,target=/m2" \
    "$image" "$@"
