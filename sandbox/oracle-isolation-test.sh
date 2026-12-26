#!/usr/bin/env sh
# Proves that the sandbox cannot see the hidden oracle store (CLAUDE.md security rules, ADR 0008).
#   1. sandbox/run.sh refuses a workspace or repository that is inside the store, contains it,
#      reaches it through a symlink, or injects a mount option through its name.
#   2. The mounts of a real run have no source inside the store.
#   3. A search of the whole sandbox filesystem for the variant's canary finds nothing.
#   4. Positive control: the same search with the store mounted finds the canary, so step 3 can fail.
# Author: Ignacio Rodriguez Caro
# Usage: sandbox/oracle-isolation-test.sh <variant>   (after targets/build.sh <variant>)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
variant=${1:?usage: oracle-isolation-test.sh <variant>}
case "$variant" in
    ''|*[!a-z0-9-]*) echo "bad variant name: $variant" >&2; exit 64 ;;
esac
data="$repo_root/.data"
store="$data/oracle-store"
workspace="$data/sandbox/$variant/workspace"
m2="$data/sandbox/$variant/m2"
run="$repo_root/sandbox/run.sh"
failures=0
# fail <text>: reports a failure. The test goes on and fails at the end.
fail() { echo "FAIL $1"; failures=$((failures + 1)); }

[ -d "$workspace" ] && [ -d "$m2" ] || { echo "no sandbox copy for $variant: run targets/build.sh first"; exit 2; }
canary=$(sed -n 's/.*"canary": "\(MIGRA-ORACLE-CANARY-[0-9a-f]*\)".*/\1/p' "$store/$variant/manifest.json")
[ -n "$canary" ] || { echo "no canary in the manifest of $variant"; exit 2; }

# refused <workspace> <repository> <what it is>: run.sh must refuse these mounts with status 66.
refused() {
    status=0
    sh "$run" --dry-run 8 "$1" "$2" true >/dev/null 2>&1 || status=$?
    [ "$status" -eq 66 ] || fail "run.sh accepted $3 (exit $status)"
}
refused "$store/$variant" "$m2" "a workspace inside the oracle store"
refused "$workspace" "$store" "the oracle store as the repository"
refused "$data" "$m2" "a workspace that contains the oracle store"
link="$data/sandbox/$variant/store-link"
rm -f "$link" && ln -s "$store/$variant" "$link"
refused "$link" "$m2" "a symlink into the oracle store"
rm -f "$link"
# docker reads "a,source=b" in --mount as a second source, so a comma in a directory name must be refused.
comma="$data/sandbox/$variant/x,source="
mkdir -p "$comma$store/$variant"
refused "$comma$store/$variant" "$m2" "a directory name that injects a mount source"
rm -rf "$comma"

store_real=$(cd "$store" && pwd -P)
mounts=$(sh "$run" --dry-run 8 "$workspace" "$m2" true)
echo "$mounts" | while read -r _ source _; do
    case "$source/" in "$store_real"/*) echo "inside" ;; esac
done | grep -q inside && fail "a mount source lies inside the oracle store"

search='grep -rlF --exclude-dir=proc --exclude-dir=sys --exclude-dir=dev "$0" / 2>/dev/null; true'
found=$(sh "$run" 8 "$workspace" "$m2" sh -c "$search" "$canary")
[ -z "$found" ] || fail "the sandbox can read the canary at: $found"

control=$(docker run --rm --read-only --network none --user "$(id -u):$(id -g)" --cap-drop ALL \
    --security-opt no-new-privileges --tmpfs /tmp:rw,size=16m \
    --mount "type=bind,source=$store/$variant,target=/leak,readonly" \
    migra-sandbox:jdk8 sh -c "$search" "$canary")
echo "$control" | grep -q '^/leak/' || fail "positive control: the canary was not found with the store mounted"

if [ "$failures" -gt 0 ]; then
    echo "oracle isolation test: $failures failure(s)"
    exit 1
fi
echo "oracle isolation test: passed (5 refusals, mount check, canary absent, positive control found it)"
