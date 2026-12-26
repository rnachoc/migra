#!/usr/bin/env sh
# Opens the pull request of a step that passed the gate and prints its number (ADR 0017). It goes into the branch of the
# step before, so a reviewer sees one step at a time. The account of Migra does it, which cannot merge.
# Author: Ignacio Rodriguez Caro
# Usage: forge/publish.sh <step-dir> <code-dir> <facts-file> <request-file>
#   Needs the accounts and the repository of forge/lib/forge.sh, in the project MIGRA_COMPOSE_PROJECT.
#   The text of the pull request stays in <step-dir>/pull-request/.
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 4 ] || { sed -n 's/^# Usage/usage/p' "$0" >&2; exit 64; }
step_dir=$1 code=$2 facts=$3 request=$4
# shellcheck source=forge/lib/forge.sh
. "$repo_root/forge/lib/forge.sh"

# field <name>: reads one line of the request, which core/step-runner.sh has checked.
field() { sed -n "s/^$1=//p" "$request"; }
target=$(field target) step=$(field step) base=$(field base) run=$(field run)
prefix=migra/$(echo "$run" | cut -c1-8)
if [ "$base" = - ]; then base=main; else base=$prefix/$base; fi

report=$step_dir/pull-request
mkdir -p "$report"
docker run --rm --network none --read-only --user "$(id -u):$(id -g)" --cap-drop ALL --security-opt no-new-privileges \
    -v "$repo_root/forge:/forge:ro" -v "$step_dir:/step:ro" -v "$facts:/facts:ro" -v "$request:/request:ro" \
    -v "$report:/report" "$PYTHON_IMAGE" python -I -B /forge/evidence.py /step /facts /request /report
title=$(cat "$report/title.txt")

# The date of the facts, so that a second try makes the same commit.
forge_push migra "$code" "maintainer/$target" "$base" "$prefix/$step" "$title" "$(date -u -r "$facts" +%Y-%m-%dT%H:%M:%SZ)"
attention=''
[ "$(field warnings)" = - ] || attention=--attention
# shellcheck disable=SC2086
forge_api migra -v "$report:/report:ro" -- open maintainer "$target" "$base" "$prefix/$step" "$title" /report/body.md \
    $attention
