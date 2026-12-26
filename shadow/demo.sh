#!/usr/bin/env sh
# Shows what shadow traffic is for (ADR 0019): a new version that gives the same answers to the whole recorded scenario,
# and that the traffic of clients still catches.
# The new version is the synthetic application after the recipes of the step commons-lang-3. With commons-lang 3,
# isAlpha refuses an empty text, so a product with an empty family code is not valid any more. The scenario has no
# request like that, and a form with an empty field sends one.
# At the same time, the legacy application is compared with itself. It has to pass.
# Author: Ignacio Rodriguez Caro
# Usage: shadow/demo.sh <variant>   (through make test-shadow, after targets/build.sh <variant>)
# Output: a new directory in .data/shadow with the logs and, for each of the two cases, report.json, events.jsonl (what
#         Kafka got) and divergences.jsonl (requests that can be replayed)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
variant=${1:?usage: shadow/demo.sh <variant>}
SEED=${SEED:-2026} REQUESTS=${REQUESTS:-3000}
data=$repo_root/.data
env_dir=$data/targets/$variant/env
legacy=$data/build/$variant/app
jar=$repo_root/shadow/target/shadow.jar
topic=migra.shadow.divergences
: "${MAVEN_JDK25_IMAGE:?run through make}" "${PYTHON_IMAGE:?run through make}"
[ -f "$jar" ] || { echo "the proxy is not built (run make shadow)" >&2; exit 65; }
[ -d "$legacy" ] || { echo "no build for $variant: run targets/build.sh $variant first" >&2; exit 65; }
MIGRA_COMPOSE_PROJECT=migra-shadow
export MIGRA_COMPOSE_PROJECT
# shellcheck source=sandbox/gate-service.sh
. "$repo_root/sandbox/gate-service.sh"
# shellcheck source=core/lib/services.sh
. "$repo_root/core/lib/services.sh"
# shellcheck source=targets/lib/brisa-stack.sh
. "$repo_root/targets/lib/brisa-stack.sh"

name=migra-shadow-$$
step=shadow-$$
mkdir -p "$data/shadow"
output=$(mktemp -d "$data/shadow/$(date +%Y%m%d-%H%M%S)-XXXX")
# Runs at every end. The results stay.
clean() {
    for case in trap same; do
        docker rm -f "$name-$case-proxy" >/dev/null 2>&1 || true
        stop_stack "$name-$case-old"
        stop_stack "$name-$case-new"
    done
    stop_services "$name"
    stop_gate
    [ ! -d "$data/steps/$step" ] || sh "$repo_root/sandbox/step.sh" remove "$step" >/dev/null 2>&1 || true
}
trap clean EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# fail <why> [log]: ends the demo.
fail() {
    echo "FAIL $1" >&2
    [ -z "${2:-}" ] || tail -30 "$2" >&2
    exit 1
}

# hardened <docker run options...>: a container without rights on this machine.
hardened() {
    docker run --user "$(id -u):$(id -g)" --read-only --cap-drop ALL --security-opt no-new-privileges \
        --pids-limit 512 --memory 1g --tmpfs /tmp:rw,size=64m "$@"
}

# shadow <case> <new-app-dir>: puts the proxy before both versions, plays the clients and keeps the results.
shadow() {
    id=$name-$1 results=$output/$1
    mkdir -p "$results"
    start_stack "$id-old" "$legacy" "$env_dir" || return 1
    start_stack "$id-new" "$2" "$env_dir" || return 1
    classes=$(cd "$legacy" && find . -path '*/target/classes' -type d | sed 's|^\.|/app|' | sort | paste -sd, -)
    docker exec "$name-kafka" /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --create --topic "$topic.$1" \
        --partitions 1 --replication-factor 1 >/dev/null || return 1
    # Both versions are called app in their own network, so the proxy uses the names of the containers.
    hardened -d --name "$id-proxy" --network "$name" -v "$jar:/shadow.jar:ro" -v "$legacy:/app:ro" \
        -v "$repo_root/targets/replay/brisa/rules.yaml:/rules.yaml:ro" -v "$results:/out" --entrypoint sh \
        "$MAVEN_JDK25_IMAGE" -c "until curl -fsS -o /dev/null http://$id-old-app:8080/health \
            && curl -fsS -o /dev/null http://$id-new-app:8080/health; do sleep 1; done 2>/dev/null
            exec java -jar /shadow.jar --legacy http://$id-old-app:8080 --candidate http://$id-new-app:8080 \
            --classes $classes --rules /rules.yaml --kafka kafka:9092 --topic $topic.$1 \
            --divergences /out/divergences.jsonl" >/dev/null || return 1
    docker network connect "$id-old" "$id-proxy"
    docker network connect "$id-new" "$id-proxy"
    tries=0
    until docker logs "$id-proxy" 2>&1 | grep -q '^shadow: ready'; do
        tries=$((tries + 1))
        [ "$tries" -lt 120 ] || { docker logs "$id-proxy" 2>&1 | tail -20; return 1; }
        sleep 1
    done
    hardened --rm --network "$name" -v "$repo_root/shadow/demo/traffic.py:/traffic.py:ro" \
        -v "$legacy/$(read_env "$env_dir/app.env" WEB_MODULE)/src/main/resources/users.properties:/users:ro" \
        "$PYTHON_IMAGE" python -I -B /traffic.py "http://$id-proxy:8080" /users "$SEED" "$REQUESTS" || return 1
    tries=0
    until docker exec "$id-proxy" curl -fsS http://localhost:9090/report >"$results/report.json" \
        && grep -q '"pending" : 0,' "$results/report.json"; do
        tries=$((tries + 1))
        [ "$tries" -lt 120 ] || { echo "the new version did not answer everything"; return 1; }
        sleep 1
    done
    # The console consumer ends with an error when nothing more comes, which is how this one has to end.
    docker exec "$name-kafka" /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
        --topic "$topic.$1" --from-beginning --timeout-ms 5000 2>/dev/null >"$results/events.jsonl" || true
}

# number <case> <field>: prints a number of a report.
number() { sed -n "s/.*\"$2\" : \([0-9]*\),*$/\1/p" "$output/$1/report.json" | head -1; }

# The new version, made by the recipes alone, and the recorded scenario.
start_gate >"$output/gate.log" 2>&1 || fail "the Maven gate did not start" "$output/gate.log"
docker network create "$name" >/dev/null
start_kafka "$name"
sh "$repo_root/sandbox/step.sh" create "$step" 8 "$data/targets/$variant/app" >/dev/null
sh "$repo_root/verifier/measure-step.sh" "$step" commons-lang-3 8 8 1 "$legacy" >"$output/facts" 2>"$output/step.log" \
    || fail "the step commons-lang-3" "$output/step.log"
grep -qx 'build.exit_status 0' "$output/facts" || fail "the new version does not build" "$output/facts"
grep -qx 'tests.failed 0' "$output/facts" || fail "the tests of the application notice the trap" "$output/facts"
new=$data/steps/$step/runs/build
[ -f "$data/replay/$variant/baseline.jsonl" ] \
    || sh "$repo_root/verifier/replay.sh" record "$variant" >"$output/record.log" 2>&1 \
    || fail "the recording" "$output/record.log"
sh "$repo_root/verifier/replay.sh" compare "$variant" shadow "$new" >"$output/replay.log" 2>&1 \
    || fail "the recorded scenario already finds a difference" "$output/replay.log"
echo "recorded scenario: $(grep '^compared' "$output/replay.log")"

wait_for_kafka "$name"
shadow trap "$new" >"$output/trap.log" 2>&1 & trap_job=$!
shadow same "$legacy" >"$output/same.log" 2>&1 & same_job=$!
wait "$trap_job" || { wait "$same_job" || true; fail "the shadow of the new version" "$output/trap.log"; }
wait "$same_job" || fail "the shadow of the legacy application" "$output/same.log"

for case in same trap; do
    echo "$case: $(grep '^traffic' "$output/$case.log")"
    echo "$case: $(number "$case" compared) compared, $(number "$case" different) different," \
        "$(number "$case" uncertain) uncertain, $(number "$case" usedPercent)% of the operations," \
        "verdict $(sed -n 's/.*"verdict" : "\([A-Z]*\)".*/\1/p' "$output/$case/report.json")"
done
grep -q '"verdict" : "PROMOTE"' "$output/same/report.json" \
    || fail "the same application is not promoted" "$output/same/report.json"
grep -q '"verdict" : "REJECT"' "$output/trap/report.json" || fail "the trap was not found" "$output/trap/report.json"
# On a slow machine a read that overlaps with a write can be different before that, and it says that it is not sure.
first=$(grep -m1 '"uncertain":false' "$output/trap/events.jsonl")
echo "first divergence: $first"
case "$first" in
    *'"operation":"POST /api/products"'*'"afterWrite":false,"expected":201,"actual":400'*) ;;
    *) fail "the first divergence is not the empty family code" ;;
esac
id=$(echo "$first" | sed 's/^{"id":"\([0-9]*\)".*/\1/')
grep "^{\"request\":{\"id\":\"$id\"," "$output/trap/divergences.jsonl" | grep -q 'familyCode\\": \\"\\"' \
    || fail "the request kept for it is another one"
[ "$(wc -l <"$output/trap/events.jsonl")" -eq "$(($(number trap different) + $(number trap uncertain)))" ] \
    || fail "Kafka does not have every divergence"
# An event has the names of the fields that changed, and nothing that a client sent. The file on this machine has both.
grep -q 'SKU-.*Carpeta' "$output/trap/divergences.jsonl" || fail "the requests to replay have no values"
! grep -q 'SKU-\|Carpeta\|admin' "$output/trap/events.jsonl" || fail "an event has data of a client"
echo "shadow: every check passed (reports in $output)"
