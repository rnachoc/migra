#!/usr/bin/env sh
# Builds the characterization tests of a legacy application (ADR 0013). A program proposes tests, and the rest of this
# script decides: a test stays only if it compiles, passes in three runs and raises the mutation score of PIT.
# Everything that runs code of the application or of a proposed test runs in the sandbox, without network.
# Author: Ignacio Rodriguez Caro
# Usage: verifier/characterize.sh <variant> [directory with more proposed tests]
#   (through make, after targets/build.sh <variant>, make observer and make verifier)
# With SCOPE=<package> it only looks at the classes in that package, which is faster. RUN_SECONDS is the limit of a run.
# Output in .data/characterization/<variant>: src/characterization/java, report.json and rejected.txt
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
variant=${1:?usage: characterize.sh <variant> [directory with more proposed tests]}
case "$variant" in
    ''|*[!a-z0-9-]*) echo "bad variant name: $variant" >&2; exit 64 ;;
esac
more=${2:+$(cd "$2" && pwd)} || exit 64
: "${MAVEN_JDK25_IMAGE:?run through make}"
# shellcheck source=targets/lib/brisa-stack.sh
. "$repo_root/targets/lib/brisa-stack.sh"

data=$repo_root/.data
sandbox=$data/sandbox/$variant
env_file=$data/targets/$variant/env/app.env
output=$data/characterization/$variant
work=$output/work
# A test of the application that takes longer than this would run again for each mutant that it reaches.
max_test_millis=2000
[ -d "$sandbox/workspace" ] || { echo "no build for $variant: run targets/build.sh $variant first" >&2; exit 65; }
[ -f "$repo_root/observer/target/observer.jar" ] || { echo "run make observer first" >&2; exit 65; }

rm -rf "$output"
mkdir -p "$work/app" "$work/lib" "$work/support" "$work/empty-m2"
# The libraries, also the ones that only the tests need. This is a build without network, like the one of build.sh.
app=$sandbox/workspace
sh "$repo_root/sandbox/run.sh" 8 "$app" "$sandbox/m2" mvn -o -B -q -Dmaven.repo.local=/m2/repository -DskipTests \
    package dependency:copy-dependencies -DincludeScope=test -DoutputDirectory=/workspace/target/test-lib
cp "$app/target/test-lib/"*.jar "$work/lib/"
for module in "$app"/*/target/classes; do
    name=$(basename "${module%/target/classes}")
    mkdir "$work/app/$name"
    cp -R "$module" "$work/app/$name/classes"
    [ ! -d "${module%/classes}/test-classes" ] || cp -R "${module%/classes}/test-classes" "$work/app/$name/test-classes"
    # The jar of the module has the same classes, and PIT would not see a change to the other copy.
    rm -f "$work/lib/$name"-*.jar
done
cp -R "$repo_root/observer/target/tools" "$work/tools"
cp "$repo_root/observer/target/observer.jar" "$repo_root/verifier/characterize-steps.sh" "$work/"
helper=io/github/rnachoc/migra/observer/Observed.java
mkdir -p "$work/support/${helper%/*}"
cp "$repo_root/observer/src/main/java/$helper" "$work/support/$helper"

# The package that has every class of the application.
package=$(cd "$work/app" && find . -path '*/classes/*.class' | sed 's|^\./[^/]*/classes/||; s|/[^/]*$||' | sort -u \
    | awk -F/ 'NR == 1 { n = split($0, p, "/"); next }
               { for (i = 1; i <= n; i++) if ($i != p[i]) { n = i - 1 } }
               END { for (i = 1; i <= n; i++) printf "%s%s", (i > 1 ? "." : ""), p[i] }')
[ -n "$package" ] || { echo "the classes of $variant have no package in common" >&2; exit 65; }
jvm_args=$(read_env "$env_file" JVM_ARGS)
check_jvm_args "$jvm_args" || exit 65

# step <arguments...>: runs one step in the sandbox.
step() {
    sh "$repo_root/sandbox/run.sh" --timeout 1200 8 "$work" "$work/empty-m2" \
        env PACKAGE="$package" JVM_ARGS="$jvm_args" SCOPE="${SCOPE:-}" RUN_SECONDS="${RUN_SECONDS:-}" sh /workspace/characterize-steps.sh "$@"
}
# verifier <arguments...>: runs one command of the verifier, which only sees the working directory.
verifier() {
    docker run --rm --network none --read-only --tmpfs /tmp --user "$(id -u):$(id -g)" --entrypoint java \
        --cap-drop ALL --security-opt no-new-privileges -v "$repo_root/verifier/target/verifier-app.jar:/verifier.jar:ro" \
        -v "$work:/work" -w /work "$MAVEN_JDK25_IMAGE" -jar /verifier.jar "$@"
}
# names <list of sources>: prints the class names of some source files.
names() { sed 's|^proposed/||; s|\.java$||; s|/|.|g' "$1"; }
# reject <list> <smaller list> <reason>: writes down what is in the first list and not in the second one.
reject() { sort "$2" | comm -23 "$1" - | sed "s|\$|: $3|" >>"$output/rejected.txt"; }

step propose
[ -z "$more" ] || cp -R "$more/." "$work/proposed/"
cd "$work"
find "proposed/$(echo "${SCOPE:-$package}" | tr . /)" -name '*Test.java' | sort >sources.txt
names sources.txt >proposed.names
find app -path '*/test-classes/*Test.class' | sed 's|.*/test-classes/||; s|\.class$||; s|/|.|g' | sort >own.names

step compile sources.txt tests
names sources.txt >compiled.names
reject proposed.names compiled.names "does not compile"

# Three runs, each one in a new JVM and in another order. The tests of the application run once, to know their time.
pids=''
for n in 1 2 3; do
    step run compiled.names tests "run-$n.tsv" "$n" & pids="$pids $!"
done
step run own.names tests own.tsv 1 & pids="$pids $!"
for pid in $pids; do wait "$pid" || exit 1; done
verifier passed --runs run-1.tsv,run-2.tsv,run-3.tsv --tests compiled.names --out stable.names
reject compiled.names stable.names "did not pass three times"
verifier passed --runs own.tsv --tests own.names --max-millis "$max_test_millis" --out fast.names
sort fast.names | comm -23 own.names - >slow.names
slow=$(paste -sd, slow.names)

# The proposed tests that failed must not be in the class path of PIT.
grep -Fxf stable.names proposed.names | sed 's|\.|/|g; s|^|proposed/|; s|$|.java|' >stable.txt || true
step compile stable.txt stable
step mutate pit-before false "$slow" & before=$!
step mutate pit-matrix true "$slow" stable & matrix=$!
wait "$before" || exit 1
wait "$matrix" || exit 1
verifier select --mutations pit-matrix/mutations.xml --tests stable.names --out kept.tsv
cut -f1 kept.tsv | sort >kept.names
reject stable.names kept.names "does not raise the mutation score"

sed 's|\.|/|g; s|^|proposed/|; s|$|.java|' kept.names >kept.txt
step compile kept.txt kept
step mutate pit-after false "$slow" kept
verifier score --proposed proposed.names --compiled compiled.names --stable stable.names --kept kept.names \
    --slow slow.names --before pit-before/mutations.xml --after pit-after/mutations.xml --out report.json
cp report.json "$output/report.json"

# The kept tests go to the protected path of the safety net, with the class that they need.
net=$output/src/characterization/java
mkdir -p "$net/${helper%/*}"
cp "support/$helper" "$net/$helper"
while read -r source; do
    mkdir -p "$net/$(dirname "${source#proposed/}")"
    cp "$source" "$net/${source#proposed/}"
done <kept.txt
echo "characterization tests of $variant in $net"
