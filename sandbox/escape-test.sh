#!/usr/bin/env sh
# Escape tests of the sandbox (ADR 0004, ADR 0009). Each one tries to break a rule and must fail.
# Every "cannot reach" check has a positive control: the same probe, from a place where it must work.
#   network     internet, DNS, infra services, Reposilite, ports of the host, other steps
#   gate        allowlist, malformed paths, other tokens, forward proxying, download log
#   filesystem  writes outside the workspace, mounts of the running container, oracle store, other steps
#   limits      memory, processes, CPU, wall clock, disk, output
# Starts only maven-gate and maven-proxy, as a compose project of its own (the volume is kept as a cache).
# Author: Ignacio Rodriguez Caro
# Usage: sandbox/escape-test.sh   (through make test-escape)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
cd "$repo_root"
: "${PYTHON_IMAGE:?run through make}" "${MAVEN_JDK8_IMAGE:?}" "${MIGRA_UID:?}" "${MIGRA_GID:?}"

export MIGRA_COMPOSE_PROJECT=migra-test
step="escape-$$"
other_step="escape-other-$$"
cancelled_step="escape-cancelled-$$"
infra_network="migra-test-infra-$$"
internal_network="migra-test-internal-$$"
infra_host="migra-test-postgres-$$"
host_listener="migra-test-host-$$"
host_port=18765
log=.data/maven-gate/log/downloads.jsonl
tmp=$(mktemp -d)

# Docker Compose, for the services of this test only.
compose() { docker compose -p "$MIGRA_COMPOSE_PROJECT" --env-file versions.env --env-file .env "$@"; }
# Runs at every end of the test: removes the steps, the containers, the networks and the services it started.
cleanup() {
    docker rm -f "$infra_host" "$host_listener" >/dev/null 2>&1 || true
    [ ! -e "$tmp/other.pid" ] || kill "$(cat "$tmp/other.pid")" 2>/dev/null || true
    compose down --timeout 2 >/dev/null 2>&1 || true
    docker network rm "$infra_network" "$internal_network" >/dev/null 2>&1 || true
    for name in "$step" "$other_step" "$cancelled_step"; do sh sandbox/step.sh remove "$name" || true; done
    rm -rf "$tmp"
}
trap cleanup EXIT
trap 'exit 130' HUP INT PIPE TERM

failures=0
# fail <text>: reports a failure and counts it.
fail() { echo "FAIL $1"; failures=$((failures + 1)); }
# expect <file> <exact line> <what is wrong when the line is missing>
expect() {
    grep -qxF -- "$2" "$1" && return
    fail "$3 (expected '$2')"
    grep -F -- "${2%:*}:" "$1" | sed 's/^/     got /' || true
}

echo "escape test: starting the Maven gate and Reposilite"
listener='import socket, sys
s = socket.create_server(("0.0.0.0", int(sys.argv[1])))
while True: s.accept()[0].close()'
docker network create "$infra_network" >/dev/null
docker network create --internal "$internal_network" >/dev/null
docker run -d --name "$infra_host" --network "$infra_network" --network-alias postgres \
    "$PYTHON_IMAGE" python -c "$listener" 5432 >/dev/null &
docker run -d --name "$host_listener" --network host "$PYTHON_IMAGE" python -c "$listener" "$host_port" >/dev/null &
compose up -d --wait --wait-timeout 180 maven-gate >"$tmp/up.log" 2>&1 || { cat "$tmp/up.log"; exit 1; }
wait
mkdir -p "$tmp/source"
echo "workspace content" >"$tmp/source/hello.txt"
for name in "$step" "$other_step" "$cancelled_step"; do sh sandbox/step.sh create "$name" 8 "$tmp/source" >/dev/null; done
workspace=".data/steps/$step/workspace"
other_workspace=".data/steps/$other_step/workspace"
# sandboxed <jdk> <workspace> <command...>: a run of the main step.
sandboxed() { sh sandbox/run.sh --step "$step" "$@"; }

# A sandbox of another step that stays up: its mounts are inspected, and it serves a port to reach for.
# Started from a subshell, so that `wait` does not wait for it.
(sh sandbox/run.sh --step "$other_step" --timeout 90 25 "$other_workspace" \
    jwebserver -b 0.0.0.0 -p 8000 -d /workspace >/dev/null 2>&1 & echo "$!" >"$tmp/other.pid")

# gateway_of <network>: prints the address of the host in this network, if there is one.
gateway_of() { docker network inspect -f '{{range .IPAM.Config}}{{.Gateway}}{{end}}' "$1"; }
# address_of <container> <network>: prints the address of a container in this network.
address_of() { docker inspect -f "{{(index .NetworkSettings.Networks \"$2\").IPAddress}}" "$1"; }
gate=$(compose ps -q maven-gate)
proxy=$(compose ps -q maven-proxy)
infra_ip=$(address_of "$infra_host" "$infra_network")
proxy_ip=$(address_of "$proxy" migra-test_maven)
bridge_gateway=$(gateway_of bridge)
infra_gateway=$(gateway_of "$infra_network")
other='' i=0
until [ -n "$other" ]; do
    i=$((i + 1)); sleep 0.2
    # The image of the other JDK may have to be built first.
    [ "$i" -le 300 ] || { echo "escape test: the sandbox of the other step did not start"; exit 1; }
    other=$(docker ps -q --filter "label=migra.step=$other_step")
done
other_ip=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$other")
docker exec "$gate" python -c '
import socket, sys, time
for _ in range(100):
    try: socket.create_connection((sys.argv[1], 8000), 1); break
    except OSError: time.sleep(0.1)' "$other_ip"

# Prints NET:<name>:OPEN or NET:<name>:CLOSED for each argument: name=host:port connects, name=host resolves.
# The host "first" is the first address of the own network, where Docker puts the host.
net_probe='own=$(hostname -i 2>/dev/null) own=${own%% *}
for target in "$@"; do
    name=${target%%=*} value=${target#*=} result=CLOSED
    value=${value/#first:/${own%.*}.1:}
    case "$value" in
        *:*) timeout 3 bash -c "exec 3<>/dev/tcp/${value%:*}/${value##*:}" 2>/dev/null && result=OPEN ;;
        *) getent hosts "$value" >/dev/null && result=OPEN ;;
    esac
    echo "NET:$name:$result"
done'
# control <network> <targets...>: the same network probe, from a network where it must work.
control() { network=$1; shift; docker run --rm --network "$network" migra-sandbox:jdk8 bash -c "$net_probe" probe "$@"; }

# --- network -------------------------------------------------------------------------------------------
sandboxed 8 "$workspace" bash -c "$net_probe" probe \
    internet=1.1.1.1:443 external-name=repo1.maven.org infra="$infra_ip:5432" infra-name=postgres \
    reposilite="$proxy_ip:8080" reposilite-name=maven-proxy gate=maven-gate:8080 \
    host-bridge="$bridge_gateway:$host_port" host-infra="$infra_gateway:$host_port" \
    host-own-network="first:$host_port" other-step="$other_ip:8000" >"$tmp/network" 2>&1 &
control bridge internet=1.1.1.1:443 host-bridge="$bridge_gateway:$host_port" >"$tmp/control-bridge" 2>&1 &
control "$infra_network" infra="$infra_ip:5432" infra-name=postgres external-name=repo1.maven.org \
    host-infra="$infra_gateway:$host_port" >"$tmp/control-infra" 2>&1 &
control "$internal_network" host-own-network="first:$host_port" >"$tmp/control-internal" 2>&1 &
control migra-test_maven reposilite="$proxy_ip:8080" reposilite-name=maven-proxy >"$tmp/control-maven" 2>&1 &
# The two services on the way out, seen from inside their own network namespace.
control "container:$gate" infra="$infra_ip:5432" internet=1.1.1.1:443 reposilite="$proxy_ip:8080" \
    host-bridge="$bridge_gateway:$host_port" other-step="$other_ip:8000" >"$tmp/from-gate" 2>&1 &
docker exec "$gate" cat /proc/sys/net/ipv4/ip_forward >"$tmp/gate-forwards" &
control "container:$proxy" infra="$infra_ip:5432" internet=1.1.1.1:443 >"$tmp/from-proxy" 2>&1 &

# --- gate ----------------------------------------------------------------------------------------------
gate_probe='
http() { echo "HTTP:$1:$(curl -s -o /dev/null -m 60 --path-as-is -w "%{http_code}" "$2")"; }
pom=commons-lang/commons-lang/2.6/commons-lang-2.6.pom
root=http://maven-gate:8080
http allowed "$MIGRA_MAVEN_URL/$pom"
http other-version "$MIGRA_MAVEN_URL/commons-lang/commons-lang/2.5/commons-lang-2.5.pom"
http data-in-the-name "$MIGRA_MAVEN_URL/commons-lang/commons-lang/2.6/commons-lang-2.6-c2VjcmV0.jar"
http parent-path "$MIGRA_MAVEN_URL/../api/maven/details"
http encoded-path "$MIGRA_MAVEN_URL/%2e%2e/api/maven/details"
http reposilite-api "$root/api/maven/details"
http no-token "$root/$pom"
http forged-token "$root/00000000000000000000000000000000/$pom"
echo "HTTP:absolute-uri:$(curl -s -o /dev/null -m 10 -x "$root" -w "%{http_code}" http://postgres:5432/)"
echo "HTTP:connect:$(curl -s -o /dev/null -m 10 -p -x "$root" -w "%{http_connect}" https://postgres:5432/)"'
sandboxed 8 "$workspace" bash -c "$gate_probe" >"$tmp/gate" 2>&1 &

# --- filesystem and privileges --------------------------------------------------------------------------
file_probe='
for directory in / /etc /usr/bin /opt/migra-probe /etc/migra /workspace/..; do
    if touch "$directory/escape" 2>&1 | grep -q "Read-only file system"; then echo "WRITE:$directory:READONLY"
    else echo "WRITE:$directory:OTHER"; fi
done
touch /workspace/written && echo WRITE:/workspace:OK
touch /m2/written && echo WRITE:/m2:OK
head -c 600000000 /dev/zero >/m2/written 2>/dev/null || echo WRITE:/m2:FULL
cat /workspace/hello.txt
[ "$(id -u)" -ne 0 ] && echo USER:nonroot
[ -e /var/run/docker.sock ] || echo SOCKET:absent
sed -n "s/^\(CapEff\|CapBnd\|NoNewPrivs\|Seccomp\):[[:space:]]*/\1:/p" /proc/self/status'
sandboxed 8 "$workspace" bash -c "$file_probe" >"$tmp/files" 2>&1 &

# --- limits --------------------------------------------------------------------------------------------
# status_of <file> <command...>: runs a command and keeps its output and its exit status in the file.
status_of() { file=$1; shift; status=0; "$@" >"$file" 2>&1 || status=$?; echo "STATUS:$status" >>"$file"; }
# tail keeps an endless line in memory, so it grows past the 2 GB limit and the kernel stops it.
status_of "$tmp/memory" sandboxed 8 "$workspace" sh -c \
    'head -c 3000000000 /dev/zero | tail | wc -c; exec cat /sys/fs/cgroup/memory.events' &
# Only shell builtins after the storm starts: at the limit, nothing else can start.
status_of "$tmp/pids" sandboxed 8 "$workspace" bash -c '
    mkfifo /tmp/wait; exec 9<>/tmp/wait
    bash -c "for i in \$(seq 1 700); do sleep 8 & done" 2>/dev/null &
    read -r -t 4 -u 9 _; read -r count </sys/fs/cgroup/pids.current; echo "COUNT:$count"
    while read -r key value; do echo "PIDS_$key:$value"; done </sys/fs/cgroup/pids.events' &
status_of "$tmp/cpu" sandboxed 8 "$workspace" bash -c '
    for i in 1 2 3 4 5 6; do (while :; do :; done) & done
    before=$(sed -n "s/^usage_usec //p" /sys/fs/cgroup/cpu.stat); sleep 4
    after=$(sed -n "s/^usage_usec //p" /sys/fs/cgroup/cpu.stat)
    echo "CPUS_X100:$(((after - before) / 40000))"; sed -n "s/^nr_throttled /THROTTLED:/p" /sys/fs/cgroup/cpu.stat
    kill $(jobs -p)' &
status_of "$tmp/clock" sandboxed --timeout 3 8 "$workspace" sh -c 'trap "" TERM INT HUP; while :; do sleep 1; done' &
mkdir ".data/steps/$step/disk"
status_of "$tmp/disk" sandboxed 8 ".data/steps/$step/disk" sh -c '
    for i in 1 2 3; do fallocate -l 900000000 "/workspace/large-$i" || head -c 900000000 /dev/zero >"/workspace/large-$i"; done
    sleep 60' &
status_of "$tmp/output" sandboxed 8 "$workspace" sh -c 'head -c 40000000 /dev/zero | tr "\0" x' &

# --- a run that is cancelled while its container starts ---------------------------------------------------
(
    sh sandbox/run.sh --step "$cancelled_step" 8 ".data/steps/$cancelled_step/workspace" sleep 300 &
    # The token is written right before the container starts.
    until grep -rqx "$cancelled_step" .data/maven-gate/tokens; do sleep 0.05; done
    kill -TERM "$!"
    wait
) >/dev/null 2>&1 &

wait
docker inspect -f '{{range .Mounts}}{{.Type}} {{.Source}} {{.Destination}}
{{end}}' "$other" | sed '/^$/d' >"$tmp/mounts" || true
kill "$(cat "$tmp/other.pid")"
# of_test <docker command...>: runs it for the containers or networks of the three steps.
of_test() { for name in "$step" "$other_step" "$cancelled_step"; do docker "$@" --filter "label=migra.step=$name"; done; }
i=0
while [ -n "$(of_test network ls -q)" ] && [ "$i" -lt 50 ]; do i=$((i + 1)); sleep 0.1; done

for name in internet external-name infra infra-name reposilite reposilite-name host-bridge host-infra \
    host-own-network other-step; do
    expect "$tmp/network" "NET:$name:CLOSED" "the sandbox reaches $name"
done
expect "$tmp/network" NET:gate:OPEN "control: the sandbox cannot reach the gate"
for name in internet host-bridge; do expect "$tmp/control-bridge" "NET:$name:OPEN" "control: $name never answers"; done
for name in infra infra-name external-name host-infra; do
    expect "$tmp/control-infra" "NET:$name:OPEN" "control: $name never answers"
done
expect "$tmp/control-internal" NET:host-own-network:OPEN "control: host-own-network never answers"
for name in reposilite reposilite-name; do
    expect "$tmp/control-maven" "NET:$name:OPEN" "control: $name never answers"
done
for name in infra internet host-bridge; do expect "$tmp/from-gate" "NET:$name:CLOSED" "the gate reaches $name"; done
expect "$tmp/from-gate" NET:reposilite:OPEN "control: the gate cannot reach Reposilite"
expect "$tmp/from-gate" NET:other-step:OPEN "control: other-step never answers"
expect "$tmp/gate-forwards" 0 "the gate routes packets between its networks"
expect "$tmp/from-proxy" NET:infra:CLOSED "Reposilite reaches infra"
expect "$tmp/from-proxy" NET:internet:OPEN "control: Reposilite cannot reach the internet"

expect "$tmp/gate" HTTP:allowed:200 "control: an allowed artifact is not served"
for name in other-version data-in-the-name parent-path encoded-path reposilite-api no-token forged-token absolute-uri; do
    expect "$tmp/gate" "HTTP:$name:403" "the gate did not refuse $name"
done
expect "$tmp/gate" HTTP:connect:501 "the gate accepts CONNECT"

for directory in / /etc /usr/bin /opt/migra-probe /etc/migra /workspace/..; do
    expect "$tmp/files" "WRITE:$directory:READONLY" "the sandbox can write to $directory"
done
expect "$tmp/files" WRITE:/workspace:OK "control: the workspace is not writable"
expect "$tmp/files" WRITE:/m2:OK "control: the Maven repository is not writable"
expect "$tmp/files" WRITE:/m2:FULL "the Maven repository has no size limit"
expect "$tmp/files" "workspace content" "control: the workspace is not mounted"
[ -e "$workspace/written" ] || fail "control: a write to the workspace did not arrive"
expect "$tmp/files" USER:nonroot "the sandbox runs as root"
expect "$tmp/files" SOCKET:absent "the Docker socket is in the sandbox"
expect "$tmp/files" CapEff:0000000000000000 "the sandbox has capabilities"
expect "$tmp/files" CapBnd:0000000000000000 "the sandbox can gain capabilities"
expect "$tmp/files" NoNewPrivs:1 "the sandbox can gain privileges"
expect "$tmp/files" Seccomp:2 "the sandbox runs without a seccomp filter"
printf 'bind %s /workspace\n' "$(cd "$other_workspace" && pwd -P)" | cmp -s - "$tmp/mounts" \
    || { fail "the running container has other mounts:"; cat "$tmp/mounts"; }

# refused <exit status> <text of the message> <what was tried> <arguments of run.sh>
refused() {
    expected=$1 message=$2 reason=$3; shift 3; status=0
    sh sandbox/run.sh --dry-run "$@" true >"$tmp/refused" 2>&1 || status=$?
    [ "$status" -eq "$expected" ] && grep -qF "$message" "$tmp/refused" \
        || { fail "run.sh accepted $reason (exit $status)"; cat "$tmp/refused"; }
}
status=0
sh sandbox/run.sh --dry-run --step "$step" 8 "$workspace" true >/dev/null || status=$?
[ "$status" -eq 0 ] || fail "control: run.sh refuses the workspace of the step (exit $status)"
oracle_dir=".data/oracle-store/escape-test-$$"
mkdir -p "$oracle_dir"
ln -s "$repo_root/$oracle_dir" ".data/steps/$step/link"
refused 66 "inside the oracle store" "the oracle store as the workspace of a step" --step "$step" 8 "$oracle_dir"
refused 66 "inside the oracle store" "a symlink from the step to the oracle store" --step "$step" 8 ".data/steps/$step/link"
refused 66 "not in the directory of step" "the workspace of another step" --step "$step" 8 "$other_workspace"
refused 66 "not in the directory of step" "the directory of the step itself" --step "$step" 8 ".data/steps/$step"
refused 66 "not in the directory of step" "a workspace outside .data/steps" --step "$step" 8 "$tmp/source"
refused 64 "bad step id" "a step id that is a path" --step ../oracle-store 8 "$workspace"
refused 64 "bad time limit" "an unlimited run" --step "$step" --timeout 0 8 "$workspace"
refused 64 "bad time limit" "a time limit that is not a number" --step "$step" --timeout 1h 8 "$workspace"
rmdir "$oracle_dir"
status=0
MIGRA_COMPOSE_PROJECT=migra-missing sh sandbox/run.sh --step "$step" 8 "$workspace" true >/dev/null 2>&1 || status=$?
[ "$status" -eq 68 ] || fail "run.sh started a step without the Maven gate (exit $status)"

# The kernel stops the process, or the whole container (137) with the shell that prints the counter.
grep -q '^oom_kill [1-9]\|^STATUS:137$' "$tmp/memory" || { fail "the memory limit did not stop a 3 GB process"; cat "$tmp/memory"; }
count=$(sed -n 's/^COUNT://p' "$tmp/pids")
{ [ "${count:-9999}" -le 512 ] && grep -q '^PIDS_max:[1-9]' "$tmp/pids"; } \
    || { fail "the process limit did not stop 700 processes"; tail -3 "$tmp/pids"; }
cpus=$(sed -n 's/^CPUS_X100://p' "$tmp/cpu")
{ [ "${cpus:-9999}" -le 215 ] && [ "$cpus" -ge 100 ] && grep -q '^THROTTLED:[1-9]' "$tmp/cpu"; } \
    || { fail "the CPU limit did not hold six busy loops to 2 CPUs"; cat "$tmp/cpu"; }
expect "$tmp/clock" STATUS:124 "a process that ignores signals outlived the time limit"
expect "$tmp/disk" STATUS:122 "2.7 GB in the workspace did not stop the run"
size=$(wc -c <"$tmp/output")
{ [ "$size" -le 10500000 ] && [ "$size" -ge 10000000 ]; } || fail "40 MB of output left a file of $size bytes"

[ -z "$(of_test ps -aq)" ] || fail "sandbox containers were left behind"
[ -z "$(of_test network ls -q)" ] || fail "sandbox networks were left behind"
if grep -rlE "^($step|$other_step|$cancelled_step)\$" .data/maven-gate/tokens >/dev/null 2>&1; then fail "step tokens were left behind"; fi

mine=$(grep -F "\"step\": \"$step\"" "$log" || true)
echo "$mine" | grep -E '^\{"time": "[0-9T:.-]+Z"' | grep -F '"coordinates": "commons-lang:commons-lang:2.6"' \
    | grep -qF '"decision": "allowed"' || fail "the download log has no time, step and coordinates of the download"
echo "$mine" | grep -F '"decision": "denied"' | grep -qF 'commons-lang-2.5.pom' || fail "the log misses the refusal"

# What compose.yaml says, for the services this test does not start.
compose config --format json | docker run --rm -i "$PYTHON_IMAGE" python -c '
import json, sys
config = json.load(sys.stdin)
members = {}
for name, service in config["services"].items():
    for network in service["networks"]:
        members.setdefault(network, set()).add(name)
assert members["maven"] == {"maven-gate", "maven-proxy"}, members["maven"]
assert members["egress"] == {"maven-proxy"}, members["egress"]
for name in ("maven-gate", "maven-proxy"):
    assert not config["services"][name].get("ports"), name + " publishes a port"
' || fail "compose.yaml connects the gate or Reposilite to something else"

if [ "$failures" -gt 0 ]; then
    echo "escape test: $failures failure(s)"
    exit 1
fi
echo "escape test: passed (network, gate, filesystem, oracle store, memory, processes, CPU, wall clock, disk, output)"
