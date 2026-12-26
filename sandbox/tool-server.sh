#!/usr/bin/env sh
# Starts the tool server of a step: MCP over stdin and stdout (ADR 0010). It ends when stdin is closed.
# The container has no network and no Docker: it reads and patches the workspace, and asks for builds through files.
# sandbox/job-runner.sh runs next to it, on the host, and starts every build in the sandbox.
# The step must exist (sandbox/step.sh create), and the jar too (make tool-server).
# Author: Ignacio Rodriguez Caro
# Usage: sandbox/tool-server.sh <step-id>
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 1 ] || { echo "usage: sandbox/tool-server.sh <step-id>" >&2; exit 64; }
step=$1
case "$step" in
    ''|-*|*[!a-z0-9-]*) echo "bad step id: $step" >&2; exit 64 ;;
esac
: "${MAVEN_JDK25_IMAGE:?run through make, which loads versions.env}"
timeout_seconds=${MIGRA_BUILD_TIMEOUT:-900}
case "$timeout_seconds" in
    ''|0*|*[!0-9]*|?????*) echo "bad MIGRA_BUILD_TIMEOUT: $timeout_seconds" >&2; exit 64 ;;
esac
[ "$(id -u)" -ne 0 ] || { echo "refused: run as a non-root user" >&2; exit 67; }
step_dir=$(cd "$repo_root/.data/steps/$step" 2>/dev/null && pwd -P) || { echo "there is no step $step" >&2; exit 65; }
jar=$repo_root/sandbox/tool-server/target/tool-server.jar
[ -f "$jar" ] || { echo "there is no $jar (run make tool-server)" >&2; exit 65; }
case "$step_dir$jar" in
    *,*|*\"*) echo "refused: a path has a comma or a quote in its name" >&2; exit 66 ;;
esac

# The name is also the lock: Docker refuses a second server for the same step.
container="migra-tools-$step"
[ -z "$(docker ps -aq --filter "name=^$container\$")" ] || { echo "refused: step $step has a tool server already" >&2; exit 66; }
runner='' server=''
# Runs at every end of this script: stops the container and the job runner, which stops its build.
cleanup() {
    if [ -n "$server" ] && kill -0 "$server" 2>/dev/null; then
        docker kill "$container" >/dev/null 2>&1 || true
        wait "$server" 2>/dev/null || true
    fi
    [ -z "$runner" ] || { kill "$runner" 2>/dev/null; wait "$runner" 2>/dev/null; } || true
}
trap cleanup EXIT
trap 'exit 130' HUP INT PIPE
trap 'exit 143' TERM

# mount <directory>: prints the mount option for a directory of the step.
mount() { echo "type=bind,source=$step_dir/$1,target=/step/$1"; }
# A background command gets no stdin unless it is passed on like this.
exec 3<&0
docker run --rm -i \
    --name "$container" \
    --label "migra.step=$step" \
    --network none \
    --read-only \
    --user "$(id -u):$(id -g)" \
    --cap-drop ALL \
    --security-opt no-new-privileges \
    --pids-limit 256 \
    --memory 512m \
    --memory-swap 512m \
    --cpus 1 \
    --ulimit core=0 \
    --log-driver none \
    --tmpfs /tmp:rw,noexec,nosuid,nodev,size=16m \
    --mount "$(mount workspace)" \
    --mount "$(mount jobs/in)" \
    --mount "$(mount audit)" \
    --mount "$(mount jobs/out),readonly" \
    --mount "$(mount runs),readonly" \
    --mount "type=bind,source=$jar,target=/tool-server.jar,readonly" \
    --entrypoint java \
    "$MAVEN_JDK25_IMAGE" \
    -XX:MaxRAMPercentage=60 -XX:+UseSerialGC -jar /tool-server.jar /step "$step" "$((timeout_seconds + 300))" <&3 3<&- &
server=$!
exec 3<&- 0</dev/null
sh "$repo_root/sandbox/job-runner.sh" "$step" </dev/null >&2 &
runner=$!

status=0
wait "$server" || status=$?
server=''
exit "$status"
