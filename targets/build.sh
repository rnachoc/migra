#!/usr/bin/env sh
# Builds one generated variant, or one open source target, on JDK 8, then again offline inside the sandbox.
# Step 1 (networked, Maven Central) fills .data/m2-targets. It only ever runs on generator output, checked
# against its SHA256SUMS, and on code of a pinned commit; code changed by an agent is built offline in the sandbox only (step 2). Step 2 copies the app and that repository
# and runs `mvn -o verify` through sandbox/run.sh with no network, as the agent will in phase 2.
# Author: Ignacio Rodriguez Caro
# Usage: targets/build.sh <variant>   (after make targets or the generator has written .data/targets)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
variant=${1:?usage: build.sh <variant>}
case "$variant" in
    ''|*[!a-z0-9-]*) echo "bad variant name: $variant" >&2; exit 64 ;;
esac
data="$repo_root/.data"
src="$data/targets/$variant/app"
: "${MAVEN_JDK8_IMAGE:?run through make}"
[ -d "$src" ] || { echo "no generated app for $variant"; exit 2; }
# targets/fetch-oss.sh took the open source ones from a pinned commit.
[ -f "$data/targets/$variant/commit" ] || (cd "$src" && sha256sum --quiet -c SHA256SUMS) || { echo "the tree of $variant does not match its SHA256SUMS"; exit 2; }

build="$data/build/$variant"
sandbox_dir="$data/sandbox/$variant"
rm -rf "$build" "$sandbox_dir"
mkdir -p "$build" "$sandbox_dir" "$data/m2-targets"
cp -R "$src" "$build/app"

if ! docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp \
    -v "$build/app:/workspace" -v "$data/m2-targets:/m2" -w /workspace "$MAVEN_JDK8_IMAGE" \
    mvn -B -ntp -Dmaven.repo.local=/m2/repository verify \
    org.apache.maven.plugins:maven-dependency-plugin:3.8.1:tree -DoutputFile=/dev/null \
    org.apache.maven.plugins:maven-help-plugin:3.5.1:effective-pom -Doutput=/dev/null >"$build/build.log" 2>&1; then
    grep -E "ERROR|FAIL" "$build/build.log" | head -40
    echo "build $variant: FAILED (networked JDK 8 build, log in $build/build.log)"
    exit 1
fi
echo "build $variant: networked JDK 8 build passed"

cp -R "$src" "$sandbox_dir/workspace"
cp -R "$data/m2-targets" "$sandbox_dir/m2"
# Maven records which repository each artifact came from (central) and refuses it offline under the
# sandbox mirror id. Dropping those markers in the copy makes the cached artifacts usable as they are.
find "$sandbox_dir/m2" -name _remote.repositories -delete
# The versions of a range are in a file with the name of the repository, which is another one in the sandbox.
find "$sandbox_dir/m2" -name maven-metadata-central.xml \
    -exec sh -c 'cp "$1" "${1%central.xml}migra-maven-gate.xml"' copy {} \;
if ! sh "$repo_root/sandbox/run.sh" 8 "$sandbox_dir/workspace" "$sandbox_dir/m2" \
    mvn -o -Dmaven.repo.local=/m2/repository verify >"$sandbox_dir/build.log" 2>&1; then
    grep -E "ERROR|FAIL" "$sandbox_dir/build.log" | head -40
    echo "build $variant: FAILED (offline sandbox build, log in $sandbox_dir/build.log)"
    exit 1
fi
echo "build $variant: offline sandbox build passed"
