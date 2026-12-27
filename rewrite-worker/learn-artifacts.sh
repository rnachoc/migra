#!/usr/bin/env sh
# Finds out which artifacts the recipes and the builds after them need, for the Maven allowlist (ADR 0014).
# It runs every step of the plan of a generated application, or of an open source target at its pinned commit. The steps
# run one after the other, with a throwaway Reposilite that lets everything through and keeps a copy. So it must only run
# on code of these two kinds and never on code of an agent.
# Author: Ignacio Rodriguez Caro
# Usage: rewrite-worker/learn-artifacts.sh <app-dir> <plan-file> <new-repository-dir>   (through make maven-allowlist)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 3 ] || { echo "usage: rewrite-worker/learn-artifacts.sh <app-dir> <plan-file> <new-repository-dir>" >&2; exit 64; }
app=$1 plan=$2 output=$3
: "${REPOSILITE_IMAGE:?run through make}"
[ ! -e "$output" ] || { echo "learn: $output already exists" >&2; exit 65; }
# shellcheck source=rewrite-worker/lib/recipe-tools.sh
. "$repo_root/rewrite-worker/lib/recipe-tools.sh"

name=migra-learn-$$
mkdir -p "$repo_root/.data/learn"
work=$(mktemp -d "$repo_root/.data/learn/run-XXXXXX")
# Runs at every end: removes the containers, the network and the copies.
cleanup() {
    docker rm -fv "$name-proxy" "$name-build" >/dev/null 2>&1 || true
    docker network rm "$name" >/dev/null 2>&1 || true
    rm -rf "$work"
}
trap cleanup EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# The proxy also serves version lists here, so the recipes choose the newest versions of today.
sed 's/"\.jar", /".jar", ".xml", /' "$repo_root/sandbox/maven-proxy/shared-configuration.json" >"$work/proxy.json"
docker network create --internal "$name" >/dev/null
docker run -d --name "$name-proxy" -e REPOSILITE_OPTS=--shared-configuration=/etc/migra/shared-configuration.json \
    -v "$work/proxy.json:/etc/migra/shared-configuration.json:ro" "$REPOSILITE_IMAGE" >/dev/null
docker network connect --alias maven-proxy "$name" "$name-proxy"
tries=0
until docker exec "$name-proxy" curl -fsS http://localhost:8080/ >/dev/null 2>&1; do
    tries=$((tries + 1))
    [ "$tries" -lt 60 ] || { echo "learn: the proxy did not start" >&2; exit 1; }
    sleep 1
done

# build <jdk> <workspace> <log> <maven arguments...>: runs Maven in the image of the sandbox, with the open proxy.
build() {
    jdk=$1 workspace=$2 log=$3
    shift 3
    base_image=$(eval "echo \$MAVEN_JDK${jdk}_IMAGE")
    docker build --quiet --build-arg BASE_IMAGE="$base_image" -t "migra-sandbox:jdk$jdk" "$repo_root/sandbox" >/dev/null
    docker run --rm --name "$name-build" --network "$name" --user "$(id -u):$(id -g)" --memory 2g --cpus 4 -e HOME=/tmp \
        -e MIGRA_MAVEN_URL=http://maven-proxy:8080/releases -v "$workspace:/workspace" -v "$work/m2:/m2" \
        "migra-sandbox:jdk$jdk" mvn "$@" >"$log" 2>&1
}

mkdir "$work/m2"
cp -R "$app" "$work/app"
cp "$plan" "$work/plan.json"
worker -v "$work/plan.json:/plan.json:ro" -- steps /plan.json >"$work/steps"
while read -r step java_before java_after _; do
    recipes=$(worker -- recipes "$step" </dev/null)
    applied=yes
    if [ -n "$recipes" ]; then
        rm -rf "$work/next"
        cp -R "$work/app" "$work/next"
        # shellcheck disable=SC2086
        build "$java_before" "$work/next" "$work/log" $recipe_flags -Drewrite.activeRecipes="$recipes" \
            "$REWRITE_PLUGIN:run" </dev/null || { grep "^.ERROR" "$work/log" | head -5; applied=no; }
        # Some recipes leave a POM that Maven cannot read, and some old plugins stop the build of an open source target on a
        # new JDK before the recipes run. The next step then starts from the last good one.
        if [ "$applied" = yes ] && build "$java_after" "$work/next" "$work/log" validate </dev/null; then
            rm -rf "$work/app"
            mv "$work/next" "$work/app"
        else
            echo "learn: $step was not applied, so what only it needs is missing in the list"
        fi
    fi
    # The code often does not compile here. What counts is that Maven asks for every library and plugin.
    # shellcheck disable=SC2086
    build "$java_after" "$work/app" "$work/log" -fae -Dmaven.compiler.failOnError=false \
        -Dmaven.test.failure.ignore=true clean verify $evidence_goals </dev/null || true
    echo "learn: $step done"
done <"$work/steps"
docker cp -q "$name-proxy:/app/data/repositories/releases" "$output"
