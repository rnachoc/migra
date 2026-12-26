#!/usr/bin/env sh
# The part of characterize.sh that runs inside the sandbox, on the JDK of the legacy application.
# The workspace has: app (classes, test-classes and lib), tools (JUnit and PIT), observer.jar, and the files of each step.
# Author: Ignacio Rodriguez Caro
# Usage: characterize-steps.sh <propose|compile|run|mutate> <arguments...>
set -eu
cd /workspace

: "${PACKAGE:?}"
jvm_args=${JVM_ARGS:-}
# A test that never ends stops after this time, together with its JVM.
run_seconds=${RUN_SECONDS:-60}
classes=$(find app -mindepth 2 -maxdepth 2 -name classes | sort | sed "s|^|$PWD/|" | paste -sd: -)
test_classes=$(find app -mindepth 2 -maxdepth 2 -name test-classes | sort | sed "s|^|$PWD/|" | paste -sd: -)
libraries=$(find "$PWD/lib" "$PWD/tools" -name '*.jar' | sort | paste -sd: -)

# Proposes one test class for each class of the application.
propose() {
    mkdir -p proposed
    # shellcheck disable=SC2086
    exec java $jvm_args -cp "$PWD/observer.jar:$classes:$libraries" \
        io.github.rnachoc.migra.observer.Proposer "$PACKAGE" "${SCOPE:-$PACKAGE}" "$classes" proposed
}

# compile <list> <directory>: compiles the sources of a list. Sources with an error leave the list, and the others are
# compiled again, because the compiler writes nothing when one file is wrong.
compile() {
    list=$1 output=$2
    while [ -s "$list" ]; do
        rm -rf "$output"
        mkdir -p "$output"
        if javac -nowarn -proc:none -encoding UTF-8 -d "$output" -cp "$classes:$libraries" -sourcepath support \
            support/io/github/rnachoc/migra/observer/Observed.java "@$list" >"$output.log" 2>&1; then
            return 0
        fi
        sed -n 's|^\([^ :]*\.java\):[0-9]*: error: .*|\1|p' "$output.log" | sort -u >"$output.wrong"
        grep -vxFf "$output.wrong" "$list" >"$list.rest" || true
        # An error without a file of the list would go on forever.
        if [ ! -s "$output.wrong" ] || cmp -s "$list" "$list.rest"; then
            tail -20 "$output.log"
            return 1
        fi
        mv "$list.rest" "$list"
    done
    mkdir -p "$output"
}

# run <names> <tests> <results> <order>: runs test classes, also when some of them stop the JVM or never end.
run() {
    rm -f "$3"
    left=$(($(wc -l <"$1") + 1))
    while [ "$left" -gt 0 ]; do
        # shellcheck disable=SC2086
        timeout -s KILL "$run_seconds" java $jvm_args -cp "$PWD/$2:$PWD/observer.jar:$test_classes:$classes:$libraries" \
            io.github.rnachoc.migra.observer.TestRunner "$1" "$3" "$4" >>"$3.log" 2>&1 || true
        [ "$(tail -1 "$3" 2>/dev/null)" != "done" ] || return 0
        left=$((left - 1))
    done
    echo "the tests never finished, see $3.log"
    return 1
}

# mutate <report> <matrix> <excluded tests> [tests]: runs PIT over the whole application.
mutate() {
    # shellcheck disable=SC2086
    java -cp "${4:+$PWD/$4:}$test_classes:$classes:$libraries" \
        org.pitest.mutationtest.commandline.MutationCoverageReport \
        --reportDir "$1" --timestampedReports=false --outputFormats XML --sourceDirs proposed \
        --targetClasses "${SCOPE:-$PACKAGE}.*" --targetTests "$PACKAGE.*" --mutableCodePaths "$(echo "$classes" | tr : ,)" \
        ${3:+--excludedTestClasses "$3"} --fullMutationMatrix="$2" --threads 2 --verbose=false \
        ${jvm_args:+--jvmArgs "$(echo "$jvm_args" | tr ' ' ,)"} >"$1.log" 2>&1 || { tail -30 "$1.log"; return 1; }
}

"$@"
