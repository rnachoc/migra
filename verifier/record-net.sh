#!/usr/bin/env sh
# Records the safety net of a legacy application before anything changes: its libraries, its HTTP answers and its
# characterization tests (ADR 0017). It takes some minutes, and does nothing when the net of the same code is there and
# the programs that made it are the same.
# Author: Ignacio Rodriguez Caro
# Usage: verifier/record-net.sh <target>
#   Needs targets/build.sh <target>, the advisories (make osv-database), and make analyzer, observer and verifier.
# Output: .data/net/<target> (inventory.json, plan.json, packages.json), .data/replay/<target> and
#         .data/characterization/<target>. The agent sees none of them.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
target=${1:?usage: verifier/record-net.sh <target>}
case "$target" in ''|*[!a-z0-9-]*) echo "bad target name: $target" >&2; exit 64 ;; esac
data=$repo_root/.data
app=$data/targets/$target/app
net=$data/net/$target
[ -d "$data/build/$target/app" ] || { echo "no build for $target: run targets/build.sh $target first" >&2; exit 65; }

# digest <dir>: prints one digest for all the files of a directory.
digest() { (cd "$1" && find . -type f -not -path '*/target/*' -exec sha256sum {} + | LC_ALL=C sort -k 2 | sha256sum | cut -d' ' -f1); }
code=$(for part in "$app" "$repo_root/observer/src/main" "$repo_root/verifier/src/main"; do digest "$part"; done | paste -sd, -)
if [ "$(cat "$net/code.sha256" 2>/dev/null)" = "$code" ] && [ -f "$data/replay/$target/baseline.jsonl" ] \
    && [ -f "$data/characterization/$target/report.json" ]; then
    echo "safety net of $target: already there"
    exit 0
fi
mkdir -p "$net"
# Until the end, this is not a complete net.
echo incomplete >"$net/code.sha256"

# part <name> <command...>: runs one part and keeps its output in a log.
part() {
    name=$1
    shift
    "$@" >"$net/$name.log" 2>&1 || { tail -20 "$net/$name.log" >&2; echo "safety net: $name failed" >&2; return 1; }
    echo "safety net of $target: $name is ready"
}
part libraries sh "$repo_root/rewrite-worker/analyze.sh" "$app" "$data/sandbox/$target/m2" "$net" & libraries=$!
part answers sh "$repo_root/verifier/replay.sh" record "$target" & answers=$!
failed=0
wait "$libraries" || failed=1
wait "$answers" || failed=1
[ "$failed" -eq 0 ] || exit 1
part tests sh "$repo_root/verifier/characterize.sh" "$target"
echo "$code" >"$net/code.sha256"
