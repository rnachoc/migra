#!/usr/bin/env sh
# Analyzes the dev variants and the two open source targets and compares the reports with rewrite-worker/golden.
# The first run downloads the libraries of each target. The analysis itself has no network (rewrite-worker/analyze.sh).
# Author: Ignacio Rodriguez Caro
# Usage: rewrite-worker/golden-test.sh [--update]   (through make)
#   --update writes the golden files instead of comparing them. Read the diff before committing it.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
data=$repo_root/.data
golden=$repo_root/rewrite-worker/golden
reports=$data/golden-reports
update=${1:-}
: "${MAVEN_JDK8_IMAGE:?run through make}"
export OSV_DATABASE_DIR="$data/osv-fixture"

# prefetch <m2-name> <target...>: builds targets with network, one after the other, to fill one Maven repository. It
# only runs on code of the generator or of a pinned commit. A target whose POM files did not change is skipped.
prefetch() {
    m2=$data/m2-analysis/$1
    shift
    mkdir -p "$m2/stamps"
    for name in "$@"; do
        app=$data/targets/$name/app
        stamp=$( (cd "$app" && find . -name pom.xml | sort | xargs cat; cat "$repo_root/rewrite-worker/golden-test.sh") | sha256sum | cut -d' ' -f1)
        [ "$(cat "$m2/stamps/$name" 2>/dev/null)" != "$stamp" ] || continue
        build=$data/build/analysis-$name
        rm -rf "$build"
        mkdir -p "$build"
        cp -R "$app" "$build/app"
        docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp -v "$build/app:/workspace" -v "$m2:/m2" \
            -w /workspace "$MAVEN_JDK8_IMAGE" mvn -B -ntp -Dmaven.repo.local=/m2/repository test-compile \
            org.apache.maven.plugins:maven-dependency-plugin:3.8.1:tree \
            org.apache.maven.plugins:maven-help-plugin:3.5.1:effective-pom -Doutput=/dev/null \
            >"$build/build.log" 2>&1 \
            || { grep ERROR "$build/build.log" | head -20; echo "FAIL prefetch $name"; return 1; }
        rm -rf "$build/app"
        echo "$stamp" >"$m2/stamps/$name"
    done
}

# check <m2-name> <target>: analyzes one target and compares both reports.
check() {
    report=$reports/$2
    mkdir -p "$report"
    sh "$repo_root/rewrite-worker/analyze.sh" "$data/targets/$2/app" "$data/m2-analysis/$1" "$report" \
        || { echo "FAIL $2: no report"; return 1; }
    if [ "$update" = "--update" ]; then
        mkdir -p "$golden/$2"
        cp "$report/inventory.json" "$report/plan.json" "$golden/$2/"
        echo "updated $2"
        return 0
    fi
    for file in inventory.json plan.json; do
        diff -u "$golden/$2/$file" "$report/$file" >"$report/$file.diff" \
            || { head -40 "$report/$file.diff"; echo "FAIL $2: $file is not the golden one"; return 1; }
    done
    echo "ok $2"
}

# Waits for all the given processes and ends the script if one failed.
wait_all() {
    failed=0
    for process in "$@"; do wait "$process" || failed=1; done
    [ "$failed" -eq 0 ] || exit 1
}

rm -rf "$reports"
prefetch brisa dev-0 dev-1 dev-2 & brisa=$!
prefetch petclinic petclinic & petclinic=$!
prefetch jpetstore jpetstore & jpetstore=$!
wait_all "$brisa" "$petclinic" "$jpetstore"

processes=''
for target in brisa:dev-0 brisa:dev-1 brisa:dev-2 petclinic:petclinic jpetstore:jpetstore; do
    check "${target%%:*}" "${target#*:}" &
    processes="$processes $!"
done
# The list has only process ids, so it is left unquoted on purpose.
# shellcheck disable=SC2086
wait_all $processes
echo "golden test passed"
