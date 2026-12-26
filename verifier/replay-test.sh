#!/usr/bin/env sh
# Checks the replay on a generated legacy application: it is repeatable, it finds no difference between an application
# and itself, and it finds the changes of behavior that a newer Spring and a newer JDK bring.
# The changes are simulated with configuration on the legacy build, because there is no migrated application yet.
# Author: Ignacio Rodriguez Caro
# Usage: verifier/replay-test.sh <variant>   (through make, after targets/build.sh <variant>)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
variant=${1:?usage: replay-test.sh <variant>}
replay=$repo_root/verifier/replay.sh
app=$repo_root/.data/build/$variant/app
output=$repo_root/.data/replay/$variant
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT

fail() {
    echo "FAIL $1" >&2
    [ -z "${2:-}" ] || tail -30 "$2" >&2
    exit 1
}

sh "$replay" record "$variant" >"$work/record.log" 2>&1 || fail "record" "$work/record.log"
grep -E '^(recorded|[0-9]+ of [0-9]+ requests)' "$work/record.log"
grep -Eq '^([0-9]+) of \1 requests got the same answer in 3 of 3 replays$' "$work/record.log" \
    || fail "the legacy application is not repeatable" "$work/record.log"
! grep -q '^no success' "$work/record.log" || fail "an operation has no success" "$work/record.log"

# Spring MVC as Spring Framework 6 sets it by default: no slash at the end and no extension.
context=$(find "$app" -path '*/src/main/resources/spring/web-context.xml')
mkdir -p "$work/strict-paths/spring"
sed 's|<mvc:annotation-driven/>|<mvc:annotation-driven><mvc:path-matching suffix-pattern="false" trailing-slash="false"/></mvc:annotation-driven>|' \
    "$context" >"$work/strict-paths/spring/web-context.xml"
grep -q 'trailing-slash="false"' "$work/strict-paths/spring/web-context.xml" || fail "web-context.xml was not changed"

# A directory that does not exist must stop the comparison. Docker would create it, and the test would see no change.
status=0
sh "$replay" compare "$variant" typo "$app" "" "$work/no-such-directory" >/dev/null 2>&1 || status=$?
[ "$status" -eq 64 ] || fail "a wrong directory ended with $status, expected 64"

# start <name> [flags] [overrides]: compares one version in the background and keeps its status.
start() {
    name=$1
    shift
    { status=0; sh "$replay" compare "$variant" "$name" "$app" "$@" >"$work/$name.log" 2>&1 || status=$?
      echo "$status" >"$work/$name.status"; } &
}
start same
start strict-paths "" "$work/strict-paths"
# The defaults of a new JDK: UTF-8 for files and CLDR for the names of months.
start new-jdk "-Dfile.encoding=UTF-8 -Djava.locale.providers=CLDR,JRE"
wait

# expect <name> <status>: checks the status of a comparison and shows its first line.
expect() {
    [ "$(cat "$work/$1.status")" = "$2" ] || fail "$1: status $(cat "$work/$1.status"), expected $2" "$work/$1.log"
    echo "$1: $(grep '^compared' "$work/$1.log")"
}
expect same 0
expect strict-paths 1
expect new-jdk 1

# Only the requests with a slash or an extension may be different, and both kinds have to be there.
grep '^different' "$work/strict-paths.log" | grep -Ev '^different: [0-9]+ GET [^ ?]*(/|\.json)(\?[^ ]*)? ' >"$work/other" || true
[ ! -s "$work/other" ] || fail "strict-paths: other requests are different" "$work/other"
grep -Eq '^different: [0-9]+ GET [^ ?]*/(\?[^ ]*)? ' "$work/strict-paths.log" || fail "no difference for a slash"
grep -Eq '^different: [0-9]+ GET [^ ?]*\.json(\?[^ ]*)? ' "$work/strict-paths.log" || fail "no difference for an extension"
grep -q '^different: [0-9]* POST /api/imports/customers ' "$work/new-jdk.log" || fail "no difference for the charset" "$work/new-jdk.log"
echo "replay test: passed (reports in $output)"
