#!/usr/bin/env sh
# Runs the hidden oracles of one variant against its legacy build or a migrated one, outside the sandbox (docs/EVALS.md).
# PostgreSQL, the stock stub, the app and the runner share a throwaway internal network with no route out.
# Author: Ignacio Rodriguez Caro
# Usage: targets/oracle-run.sh <variant> [--summary-only]   (after targets/build.sh <variant>)
#   APP_DIR is another build of the same variant to check, and APP_IMAGE the image with the JDK to run it.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
variant=${1:?usage: oracle-run.sh <variant> [--summary-only]}
case "$variant" in
    ''|*[!a-z0-9-]*) echo "bad variant name: $variant" >&2; exit 64 ;;
esac
summary=${2:-}
data="$repo_root/.data"
app="${APP_DIR:-$data/build/$variant/app}"
env_dir="$data/targets/$variant/env"
store="$data/oracle-store/$variant"
: "${MAVEN_JDK8_IMAGE:?run through make}" "${POSTGRES_IMAGE:?}" "${PYTHON_IMAGE:?}"
[ -d "$app" ] || { echo "no build for $variant: run targets/build.sh $variant first"; exit 2; }

# shellcheck source=targets/lib/brisa-stack.sh
. "$repo_root/targets/lib/brisa-stack.sh"
run_id="migra-oracle-$$"
trap 'stop_stack "$run_id"' EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM
start_stack "$run_id" "$app" "$env_dir"

status=0
docker run --rm --network "$run_id" --user "$(id -u):$(id -g)" --read-only --cap-drop ALL \
    -v "$repo_root/targets/oracles/runner.py:/runner/runner.py:ro" -v "$store:/store:ro" \
    "$PYTHON_IMAGE" python -I /runner/runner.py --store /store --base-url http://app:8080 $summary || status=$?
if [ "$status" -ne 0 ] && [ -z "$summary" ]; then
    echo "--- app log (last 40 lines)"; docker logs "$run_id-app" 2>&1 | tail -40
fi
exit "$status"
