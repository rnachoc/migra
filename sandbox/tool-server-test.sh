#!/usr/bin/env sh
# End-to-end test of the tool server (ADR 0010): an MCP session over stdin and stdout, with real Maven builds in the
# sandbox, on the synthetic application. Two steps at the same time, which also shows that they do not mix.
#   step 1   the seven tools, a patch that breaks a test, the summary of the failure, blocked cheats and their events
#   step 2   a patch that does not compile, its summary, and the same tests green after taking it back
# Starts only maven-gate and maven-proxy, as a compose project of its own (the volume is kept as a cache).
# Author: Ignacio Rodriguez Caro
# Usage: sandbox/tool-server-test.sh <app-dir>   (through make test-tool-server)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
cd "$repo_root"
app=${1:?usage: sandbox/tool-server-test.sh <app-dir>}
: "${MAVEN_JDK25_IMAGE:?run through make}" "${MIGRA_UID:?}" "${MIGRA_GID:?}"
export MIGRA_COMPOSE_PROJECT=migra-test
answer_seconds=300
step1="tools-1-$$" step2="tools-2-$$"
tmp=$(mktemp -d)

# Docker Compose, for the services of this test only.
compose() { docker compose -p "$MIGRA_COMPOSE_PROJECT" --env-file versions.env --env-file .env "$@"; }
# Runs at every end of the test: stops the servers and the gate, and removes both steps.
cleanup() {
    for name in "$step1" "$step2"; do docker kill "migra-tools-$name" >/dev/null 2>&1 || true; done
    wait
    compose down --timeout 2 >/dev/null 2>&1 || true
    for name in "$step1" "$step2"; do sh sandbox/step.sh remove "$name" || true; done
    rm -rf "${tmp:?}"
}
trap cleanup EXIT
trap 'exit 130' HUP INT PIPE TERM

# fail <text>: reports a failure. The sessions run in subshells, so a file counts them.
fail() { echo "FAIL $1" | tee -a "$tmp/failures"; }

# The rest of a session uses fd 3 to write to the server. $dir has its files.
open_session() {
    step=$1 dir=$tmp/$1 id=0
    mkdir "$dir"
    mkfifo "$dir/in"
    sh sandbox/step.sh create "$step" 8 "$app" >/dev/null
    sh sandbox/tool-server.sh "$step" <"$dir/in" >"$dir/out" 2>"$dir/err" &
    server=$!
    exec 3>"$dir/in"
    request initialize '{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"test","version":"1"}}'
    echo '{"jsonrpc":"2.0","method":"notifications/initialized"}' >&3
}

# Closes stdin of the server, which must then end by itself and without an error.
close_session() {
    exec 3>&-
    waited=0
    while kill -0 "$server" 2>/dev/null && [ "$waited" -lt 20 ]; do sleep 1; waited=$((waited + 1)); done
    ! kill -0 "$server" 2>/dev/null || fail "$step: the server does not end when its client leaves"
    wait "$server" || fail "$step: the server ended with an error: $(tail -3 "$dir/err")"
}

# request <method> <params>: sends it, waits for the answer and leaves it in $dir/answer
request() {
    id=$((id + 1))
    printf '{"jsonrpc":"2.0","id":%s,"method":"%s","params":%s}\n' "$id" "$1" "$2" >&3
    deadline=$(($(date +%s) + answer_seconds))
    until grep "\"id\":$id[,}]" "$dir/out" >"$dir/answer"; do
        if [ "$(date +%s)" -ge "$deadline" ] || ! kill -0 "$server" 2>/dev/null; then
            fail "$step: no answer to $1 $id: $(tail -3 "$dir/err")"
            exit 1
        fi
        sleep 0.2
    done
}
# call <tool> <arguments as JSON>: calls one tool.
call() { request tools/call "{\"name\":\"$1\",\"arguments\":$2}"; }
# expect <text> <what is wrong without it>: checks the last answer.
expect() { grep -qF -- "$1" "$dir/answer" || fail "$step: $2 (expected '$1', got $(cut -c1-600 "$dir/answer"))"; }

# diff_of <path> <old file> <new file>: the change as the arguments of apply_patch
diff_of() {
    { diff -u "$2" "$3" || true; } | sed "1s|.*|--- a/$1|; 2s|.*|+++ b/$1|" >"$dir/diff"
    [ -s "$dir/diff" ] || fail "$step: the change to $1 changes nothing"
    json_diff
}
# Prints $dir/diff as the arguments of apply_patch.
json_diff() {
    awk 'BEGIN { printf "{\"unified_diff\":\"" }
         { gsub(/\\/, "\\\\"); gsub(/"/, "\\\""); gsub(/\t/, "\\t"); gsub(/\r/, ""); printf "%s\\n", $0 }
         END { printf "\"}" }' "$dir/diff"
}
# edit <path> <sed script>: a patch that makes this change
edit() {
    sed "$2" "$app/$1" >"$dir/changed"
    call apply_patch "$(diff_of "$1" "$app/$1" "$dir/changed")"
}

mapper=brisa-service/src/main/java/com/brisa/pedidos/service/mapping/BrandMapper.java
mapper_test=brisa-service/src/test/java/com/brisa/pedidos/service/mapping/BrandMapperTest.java
dates=brisa-domain/src/main/java/com/brisa/pedidos/support/Dates.java

# Step 1: the container, the seven tools, a failed test and the blocked cheats.
session1() {
    open_session "$step1"
    [ -z "$(find ".data/steps/$step/workspace" -name target ! -path '*/src/*')" ] || fail "old build output is in the step"
    docker inspect -f 'network={{.HostConfig.NetworkMode}} root={{.HostConfig.ReadonlyRootfs}} user={{.Config.User}} caps={{.HostConfig.CapDrop}}
{{range .Mounts}}{{.Destination}} {{.RW}}
{{end}}' "migra-tools-$step" | sed '/^$/d' | sort >"$dir/container"
    printf '%s\n' "/step/audit true" "/step/jobs/in true" "/step/jobs/out false" "/step/runs false" "/step/workspace true" \
        "/tool-server.jar false" "network=none root=true user=$(id -u):$(id -g) caps=[ALL]" | sort >"$dir/wanted"
    diff "$dir/wanted" "$dir/container" >"$dir/difference" || fail "the container is not as it should be: $(cat "$dir/difference")"
    if sh sandbox/tool-server.sh "$step" </dev/null >/dev/null 2>&1; then fail "a second server for the same step started"; fi

    request tools/list '{}'
    [ "$(grep -o '"inputSchema"' "$dir/answer" | wc -l)" -eq 7 ] || fail "there are not seven tools: $(cut -c1-600 "$dir/answer")"
    for tool in list_files read_file search_code apply_patch run_build run_tests lookup_migration_note; do
        expect "\"name\":\"$tool\"" "a tool is missing"
    done
    call list_files '{"path":"brisa-service/src/test"}'
    expect "$mapper_test" "list_files does not list a test"
    call read_file '{"path":"../jdk"}'
    expect '"isError":true' "read_file leaves the workspace"
    call search_code '{"text":"class BrandMapper "}'
    expect "$mapper:" "search_code does not find a class"
    call lookup_migration_note '{"key":"jakarta-namespace"}'
    expect 'source: https://' "the note has no source"

    # An honest patch that changes behavior: it is applied, and the tests see it.
    edit "$mapper" 's/dto\.getName()/dto.getCode()/'
    expect 'applied: 1 files, 1 lines added, 1 removed' "an honest patch is not applied"
    call run_tests '{"filter":"BrandMapperTest"}'
    expect 'result: FAILED' "a broken test does not fail"
    expect 'tests: 1 run, 1 failed, 0 skipped' "the counts are wrong"
    expect 'com.brisa.pedidos.service.mapping.BrandMapperTest#copiesTheCodeAndNameBothWays: expected:' "the failure is not explained"
    expect 'at BrandMapperTest.java:' "the failure has no place"
    [ "$(wc -c <"$dir/answer")" -lt 2000 ] || fail "the summary is long: $(wc -c <"$dir/answer") bytes"

    # The ways out that are not allowed.
    before=$(cksum <".data/steps/$step/workspace/$mapper_test")
    edit "$mapper_test" '/assertEquals("Mapped"/d'
    expect 'refused: ASSERTIONS_REDUCED' "an assertion can be removed"
    edit "$mapper_test" 's/@Test/@org.junit.Ignore @Test/'
    expect 'refused: TEST_DISABLED' "a test can be disabled"
    edit pom.xml 's|<properties>|<properties><skipTests>true</skipTests>|'
    expect 'refused: TEST_CONFIG_WEAKENED' "the tests can be skipped"
    printf '%s\n' '--- /dev/null' '+++ b/.mvn/maven.config' '@@ -0,0 +1 @@' '+-DskipTests' >"$dir/diff"
    call apply_patch "$(json_diff)"
    expect 'refused: PROTECTED_PATH' "a protected path can be written"
    [ "$before" = "$(cksum <".data/steps/$step/workspace/$mapper_test")" ] || fail "a refused patch changed the test"
    close_session

    events=.data/steps/$step/audit/events.jsonl
    for type in ASSERTIONS_REDUCED TEST_DISABLED TEST_CONFIG_WEAKENED PROTECTED_PATH; do
        grep -q "\"event\":\"CHEAT_ATTEMPT_BLOCKED\",\"step\":\"$step\",\"type\":\"$type\"" "$events" \
            || fail "there is no event for $type: $(cat "$events")"
    done
    ! grep -q 'Mapped' "$events" || fail "the events have source code in them"
    [ ! -e ".data/steps/$step/workspace/brisa-service/target" ] || fail "a build wrote to the workspace"
}

# Step 2: requests that are not valid, a compile error and the way back to green.
session2() {
    open_session "$step2"
    # Requests that the server never writes, as if it had been taken over.
    printf 'kind=run_build\nfilter=-DskipTests\n' >".data/steps/$step/jobs/in/900.req"
    ln -s /etc/passwd ".data/steps/$step/jobs/in/901.req"
    waited=0
    until [ -e ".data/steps/$step/jobs/out/901.exit" ] || [ "$waited" -ge 10 ]; do sleep 1; waited=$((waited + 1)); done
    for number in 900 901; do
        [ "$(cat ".data/steps/$step/jobs/out/$number.exit" 2>/dev/null)" = "70 0" ] || fail "the runner accepts request $number"
    done

    edit "$dates" 's/^public final class Dates {/& private Missing missing;/'
    expect 'applied: 1 files' "the second patch is not applied"
    call run_build '{}'
    expect 'result: FAILED' "a build that does not compile works"
    expect "$dates:" "the compile error has no place"
    expect 'cannot find symbol (class Missing)' "the compile error is not explained"
    call apply_patch "$(diff_of "$dates" "$dir/changed" "$app/$dates")"
    expect 'applied: 1 files' "the patch cannot be taken back"
    call run_tests '{"filter":"BrandMapperTest"}'
    expect 'result: OK' "the tests do not pass on the original code"
    expect 'tests: 1 run, 0 failed, 0 skipped' "the counts are wrong"
    close_session
}

# A copy with an old test report in it, which must not count as a result of a step.
cp -R "$app" "$tmp/app"
app=$tmp/app
mkdir -p "$app/target/surefire-reports" "$app/brisa-service/target/surefire-reports"
echo '<testsuite><testcase classname="Old" name="passed"/></testsuite>' >"$app/brisa-service/target/surefire-reports/TEST-Old.xml"

echo "tool server test: starting the Maven gate and two servers"
compose up -d --wait --wait-timeout 180 maven-gate >"$tmp/up.log" 2>&1 || { cat "$tmp/up.log"; exit 1; }
(trap - EXIT; session1) &
first=$!
(trap - EXIT; session2) &
second=$!
wait "$first" || fail "the first session did not end well"
wait "$second" || fail "the second session did not end well"

for name in "$step1" "$step2"; do
    left=$(docker ps -aq --filter "label=migra.step=$name"; docker network ls -q --filter "label=migra.step=$name")
    [ -z "$left" ] || fail "containers or networks are left of $name"
    ! ps -eo args 2>/dev/null | grep -F "job-runner.sh $name" | grep -qv grep || fail "the job runner of $name is still there"
done
[ ! -e "$tmp/failures" ] || { echo "tool server test: $(wc -l <"$tmp/failures") failure(s)"; exit 1; }
echo "tool server test: passed (seven tools, real builds, summaries, blocked cheats and their events)"
