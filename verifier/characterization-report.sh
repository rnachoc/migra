#!/usr/bin/env sh
# Measures the mutation score of some variants before and after the characterization tests, and writes the report that is
# committed in evals/reports. Two variants run at the same time.
# Author: Ignacio Rodriguez Caro
# Usage: verifier/characterization-report.sh <variant>...   (through make characterization-report)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -gt 0 ] || { echo "usage: characterization-report.sh <variant>..." >&2; exit 64; }
logs=$repo_root/.data/characterization-logs
report=$repo_root/evals/reports/mutation-score-dev.json
mkdir -p "$logs" "$(dirname "$report")"
commit=$(git -C "$repo_root" rev-parse --short HEAD)
[ -z "$(git -C "$repo_root" status --porcelain)" ] || commit="$commit with local changes"

# measure <variant>: builds one variant and characterizes it.
measure() {
    { sh "$repo_root/targets/build.sh" "$1" && sh "$repo_root/verifier/characterize.sh" "$1"; } >"$logs/$1.log" 2>&1 \
        || { tail -30 "$logs/$1.log" >&2; echo "$1 failed, the log is in $logs/$1.log" >&2; return 1; }
    echo "$1: $(grep '^mutation score' "$logs/$1.log")"
}
running=''
for variant in "$@"; do
    # The build writes to a Maven repository that the variants share, so the first one fills it alone.
    if [ "$variant" = "$1" ]; then measure "$variant"; continue; fi
    measure "$variant" & running="$running $!"
done
for pid in $running; do wait "$pid" || exit 1; done

{
    printf '{\n  "mode": "keyless baseline",\n  "set": "dev, seed 42: for development, not for publication",\n'
    printf '  "date": "%s",\n  "commit": "%s",\n' "$(date -u +%F)" "$commit"
    printf '  "command": "make characterization-report",\n  "pit": "1.17.4 on JDK 8, default mutators, every class",\n'
    printf '  "variants": {'
    separator=''
    for variant in "$@"; do
        printf '%s\n    "%s": ' "$separator" "$variant"
        sed '2,$s/^/    /' "$repo_root/.data/characterization/$variant/report.json" | head -c -1
        separator=,
    done
    printf '\n  }\n}\n'
} >"$report"
echo "report in $report"
