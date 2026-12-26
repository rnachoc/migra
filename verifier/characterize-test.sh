#!/usr/bin/env sh
# Checks the filters of the characterization tests on one package of a generated application, together with tests that
# must not get in. The whole application takes some minutes and has its own target (make characterization-report).
# Author: Ignacio Rodriguez Caro
# Usage: verifier/characterize-test.sh <variant>   (through make, after targets/build.sh <variant>)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
variant=${1:?usage: characterize-test.sh <variant>}
output=$repo_root/.data/characterization/$variant
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT

fail() {
    echo "FAIL $1" >&2
    [ -z "${2:-}" ] || tail -40 "$2" >&2
    exit 1
}

directory=$(cd "$repo_root/.data/sandbox/$variant/workspace" && find . -path '*/src/main/java/*/service/validation' -type d)
directory=${directory#*/src/main/java/}
[ -n "$directory" ] || fail "the application has no package for its validators"
scope=$(echo "$directory" | tr / .)
mkdir -p "$work/more/$directory"
for source in "$repo_root"/verifier/bad-proposals/*.java; do
    { echo "package $scope;"; cat "$source"; } >"$work/more/$directory/$(basename "$source")"
done

SCOPE=$scope RUN_SECONDS=15 sh "$repo_root/verifier/characterize.sh" "$variant" "$work/more" >"$work/log" 2>&1 \
    || fail "characterize" "$work/log"
grep -E '^mutation score' "$work/log" || fail "no score" "$work/log"

# expect <class> <reason>: checks why a class was rejected.
expect() {
    grep -Fqx "$scope.$1: $2" "$output/rejected.txt" || fail "$1 was not rejected because it $2" "$output/rejected.txt"
}
expect DoesNotCompileTest "does not compile"
expect UsesAMissingClassTest "does not compile"
expect AlwaysFailsTest "did not pass three times"
expect PassesOnceTest "did not pass three times"
expect StopsTheJvmTest "did not pass three times"
expect NeverEndsTest "did not pass three times"
expect ChecksNothingTest "does not raise the mutation score"
# A proposed test of our own can only be rejected because the application already has a test that sees the same.
! grep 'CharacterizationTest: ' "$output/rejected.txt" | grep -Fqv ': does not raise the mutation score' \
    || fail "a test of the observer was rejected" "$output/rejected.txt"

net=$output/src/characterization/java
kept=$(find "$net" -name '*Test.java' | wc -l)
[ "$kept" -gt 0 ] || fail "no test was kept"
[ -f "$net/io/github/rnachoc/migra/observer/Observed.java" ] || fail "the kept tests lack the class that they need"
echo "characterization test: passed ($kept test classes kept, 7 wrong ones rejected)"
