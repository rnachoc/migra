#!/usr/bin/env sh
# Lets the agent work on one attempt of a step (ADR 0016). Two containers talk through pipes on this machine: the agent,
# which has no code, no Docker and no mount but its task, and the tool server, which has the workspace and no network.
# Without MIGRA_MODEL the agent has no network either. With it, it can reach the API of the model.
# Author: Ignacio Rodriguez Caro
# Usage: agent/run-agent.sh <step-id> <attempt>
#   Reads .data/steps/<step-id>/task/task.json and writes events.jsonl, facts and diagnosis.txt to
#   .data/steps/<step-id>/agent/<attempt>/
#   MIGRA_AGENT_IMAGE is the image, for two clones on one machine that must not share it.
#   MIGRA_TRAJECTORIES is a file with recorded patches, which come before the rules (fake_model.py). For the demo.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 2 ] || { echo "usage: agent/run-agent.sh <step-id> <attempt>" >&2; exit 64; }
step=$1 attempt=$2
case "$step" in ''|-*|*[!a-z0-9-]*) echo "bad step id: $step" >&2; exit 64 ;; esac
case "$attempt" in ''|0*|*[!0-9]*) echo "bad attempt: $attempt" >&2; exit 64 ;; esac
step_dir=$repo_root/.data/steps/$step
[ -f "$step_dir/task/task.json" ] || { echo "the step $step has no task" >&2; exit 65; }
out=$step_dir/agent/$attempt
mkdir -p "$out"

# The name of the key goes to Docker, and Docker reads the value from the environment. So it is in no argument.
network=none
[ -z "${MIGRA_MODEL:-}" ] || network=bridge
container="migra-agent-$step"
pipes=$(mktemp -d)
server=''
# Runs at every end: the server stops when its input is closed, or here.
# shellcheck disable=SC2329
cleanup() {
    docker rm -f "$container" >/dev/null 2>&1 || true
    [ -z "$server" ] || { kill "$server" 2>/dev/null; wait "$server" 2>/dev/null; } || true
    rm -rf "$pipes"
}
trap cleanup EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

mkfifo "$pipes/to-server" "$pipes/to-agent"
sh "$repo_root/sandbox/tool-server.sh" "$step" <"$pipes/to-server" >"$pipes/to-agent" 2>"$out/tool-server.log" &
server=$!
set --
[ -z "${MIGRA_TRAJECTORIES:-}" ] \
    || set -- -v "$MIGRA_TRAJECTORIES:/trajectories.json:ro" -e MIGRA_TRAJECTORIES=/trajectories.json
status=0
# Each side opens the pipes in the same order. In another one, both would wait for ever.
docker run --rm -i --name "$container" --network "$network" --read-only --user "$(id -u):$(id -g)" --cap-drop ALL \
    --security-opt no-new-privileges --pids-limit 256 --memory 1g --memory-swap 1g --cpus 1 \
    --tmpfs /tmp:rw,nosuid,nodev,size=256m -e HOME=/tmp -w /tmp \
    -e MIGRA_MODEL -e ANTHROPIC_API_KEY -e MIGRA_AGENT_TOOL_CALLS -e MIGRA_AGENT_TOKENS -e MIGRA_AGENT_SECONDS \
    -e MIGRA_AGENT_TURNS -e MIGRA_AGENT_USD \
    -v "$step_dir/task/task.json:/task.json:ro" -v "$out:/out" "$@" \
    "${MIGRA_AGENT_IMAGE:-migra-agent}" /task.json "$attempt" /out >"$pipes/to-server" <"$pipes/to-agent" || status=$?
wait "$server" || true
server=''
exit "$status"
