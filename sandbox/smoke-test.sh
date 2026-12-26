#!/usr/bin/env sh
# Phase 0 smoke test for the sandbox images (ADR 0004).
# For each JDK: build the image, run it with the sandbox restrictions, and check that
#   - the JDK has the expected version and compiles and runs a class,
#   - the process is not root,
#   - the root filesystem is read-only,
#   - there is no network.
# The full escape tests (Maven proxy allowlist, oracle mount, limits) are in sandbox/escape-test.sh.
# Author: Ignacio Rodriguez Caro
# Usage: sandbox/smoke-test.sh   (expects MAVEN_JDK<N>_IMAGE variables from versions.env)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
failures=0

# fail <jdk> <text>: reports a failure. The test goes on with the other checks.
fail() {
    echo "FAIL [jdk $1] $2"
    failures=$((failures + 1))
}

for jdk in 8 11 17 21 25; do
    base_var="MAVEN_JDK${jdk}_IMAGE"
    base_image=$(eval "printf '%s' \"\${$base_var:-}\"")
    if [ -z "$base_image" ]; then
        fail "$jdk" "$base_var is not set (run through make, which loads versions.env)"
        continue
    fi

    image="migra-sandbox:jdk${jdk}"
    docker build --quiet --build-arg BASE_IMAGE="$base_image" -t "$image" "$repo_root/sandbox" >/dev/null

    if [ "$jdk" = "8" ]; then expected_version="1.8"; else expected_version="$jdk"; fi

    # The checks run inside the container. Each prints OK:<name> or BAD:<name>.
    output=$(docker run --rm \
        --read-only \
        --network none \
        --user 10001:10001 \
        --cap-drop ALL \
        --security-opt no-new-privileges \
        --pids-limit 256 \
        --memory 1g \
        --cpus 1 \
        --tmpfs /tmp:rw,size=64m \
        --tmpfs /workspace:rw,size=64m,uid=10001,gid=10001 \
        --tmpfs /m2:rw,size=16m,uid=10001,gid=10001 \
        --mount "type=bind,source=$repo_root/sandbox/smoke,target=/smoke,readonly" \
        "$image" sh -c '
            check() { if eval "$2" >/dev/null 2>&1; then echo "OK:$1"; else echo "BAD:$1"; fi; }
            check not-root "[ \"$(id -u)\" != 0 ]"
            check root-read-only "! touch /opt/migra-probe/escape"
            check no-network "! getent hosts repo1.maven.org"
            check no-network-ip "! timeout 3 bash -c \"exec 3<>/dev/tcp/1.1.1.1/443\""
            check maven-present "mvn --version"
            cp /smoke/Hello.java /workspace/ && cd /workspace
            check javac "javac Hello.java"
            echo "RUN:$(java -cp /workspace Hello)"
        ' 2>&1) || true

    for name in not-root root-read-only no-network no-network-ip maven-present javac; do
        echo "$output" | grep -q "^OK:$name$" || fail "$jdk" "$name"
    done
    echo "$output" | grep -q "^RUN:hello from java $expected_version$" \
        || fail "$jdk" "expected java $expected_version, got: $(echo "$output" | grep '^RUN:' || echo none)"

    echo "sandbox jdk $jdk: checked"
done

if [ "$failures" -gt 0 ]; then
    echo "sandbox smoke test: $failures failure(s)"
    exit 1
fi
echo "sandbox smoke test: all JDK images passed"
