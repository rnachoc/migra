#!/usr/bin/env sh
# Analyzes a legacy application and writes inventory.json and plan.json (ADR 0011).
#   1. Builds a copy of it on JDK 8, in the sandbox and without network. Maven also writes its dependency trees.
#   2. Reads the class files, the libraries and the configuration on JDK 25, in a sandbox without network too.
#   3. Looks for known vulnerabilities with OSV-Scanner and a local database, again without network.
# Nothing of the application changes, and no list of its libraries leaves this machine.
# Author: Ignacio Rodriguez Caro
# Usage: rewrite-worker/analyze.sh <app-dir> <m2-dir> <output-dir>   (through make, after make analyzer)
#   m2-dir holds a Maven repository in repository/ with all that the build of the application needs.
#   OSV_DATABASE_DIR is the directory with the advisories, .data/osv by default (make osv-database).
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 3 ] || { echo "usage: rewrite-worker/analyze.sh <app-dir> <m2-dir> <output-dir>" >&2; exit 64; }
app=$1 m2=$2 output=$3
database_dir=${OSV_DATABASE_DIR:-$repo_root/.data/osv}
database=$database_dir/osv-scalibr/Maven/all.zip
analyzer=$repo_root/rewrite-worker/target/rewrite-worker.jar
: "${OSV_SCANNER_IMAGE:?run through make}"
[ -f "$app/pom.xml" ] || { echo "analyze: no pom.xml in $app" >&2; exit 65; }
[ -d "$m2/repository" ] || { echo "analyze: no repository in $m2" >&2; exit 65; }
[ -f "$database" ] || { echo "analyze: no advisory database (run make osv-database)" >&2; exit 65; }
[ -f "$analyzer" ] || { echo "analyze: the analyzer is not built (run make analyzer)" >&2; exit 65; }

mkdir -p "$repo_root/.data/analysis" "$output"
work=$(mktemp -d "$repo_root/.data/analysis/run-XXXXXX")
trap 'rm -rf "$work"' EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# fail <log> <text>: shows the end of a log and ends the script.
fail() {
    grep -E "ERROR|analyzer:|refused|stopped:|panic|Exception|OutOfMemory" "$1" | head -20 >&2 || true
    echo "analyze: $2" >&2
    exit 1
}

# The build runs code of the application, so it only gets copies. It can still lie about what it built: the report is
# advice, and the gate decides with evidence of its own.
mkdir "$work/build"
cp -R "$app" "$work/build/app"
cp -R "$m2" "$work/build/m2"
# Maven notes which repository each file came from, and the sandbox names that repository in another way. Without the
# notes it takes the files as they are, and the versions of a range need their list under the other name.
find "$work/build/m2" -name _remote.repositories -delete
find "$work/build/m2" -name maven-metadata-central.xml \
    -execdir cp maven-metadata-central.xml maven-metadata-migra-maven-gate.xml \;
# Classes of an older build would count as part of the application.
find "$work/build/app" -name pom.xml -execdir rm -rf target \;
# The versions of these two plugins run on Java 8.
sh "$repo_root/sandbox/run.sh" 8 "$work/build/app" "$work/build/m2" \
    mvn -o -B -ntp -Dmaven.repo.local=/m2/repository test-compile \
    org.apache.maven.plugins:maven-dependency-plugin:3.8.1:tree \
    -DoutputType=json -DoutputFile=target/migra-tree.json \
    org.apache.maven.plugins:maven-help-plugin:3.5.1:effective-pom -Doutput=target/migra-effective-pom.xml \
    >"$work/build.log" 2>&1 || fail "$work/build.log" "the application does not build on JDK 8 without network"

mkdir -p "$work/analysis/osv" "$work/analysis/report"
mv "$work/build/app" "$work/analysis/app"
cp "$analyzer" "$work/analysis/rewrite-worker.jar"
# analyzer <arguments...>: runs one command of the analyzer. It reads the repository that the build could not write.
analyzer() {
    sh "$repo_root/sandbox/run.sh" 25 "$work/analysis" "$m2" java -jar rewrite-worker.jar "$@" \
        >"$work/analyzer.log" 2>&1 || fail "$work/analyzer.log" "the analyzer failed"
}
analyzer packages app osv/osv-scanner.json

# Status 1 means that it found something. Maven has resolved the tree already, so the scanner must not do it.
status=0
docker run --rm --network none --read-only --user "$(id -u):$(id -g)" --cap-drop ALL \
    --security-opt no-new-privileges --pids-limit 512 --memory 1g --tmpfs /tmp:rw,size=64m -e HOME=/tmp \
    -e OSV_SCANNER_LOCAL_DB_CACHE_DIRECTORY=/db \
    -v "$database_dir:/db:ro" -v "$work/analysis/osv:/in:ro" "$OSV_SCANNER_IMAGE" \
    scan source --offline --no-resolve --all-vulns --format json -L osv-scanner:/in/osv-scanner.json \
    >"$work/osv-report.json" 2>"$work/osv.log" || status=$?
[ "$status" -le 1 ] || fail "$work/osv.log" "OSV-Scanner ended with status $status"
mv "$work/osv-report.json" "$work/analysis/osv/report.json"

analyzer report app /m2/repository osv/report.json "$(sha256sum "$database" | cut -d' ' -f1)" report
cp "$work/analysis/report/inventory.json" "$work/analysis/report/plan.json" "$output/"
