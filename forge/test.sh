#!/usr/bin/env sh
# Opens two pull requests on a real Gitea, one on top of the other, and tries to merge them with the account of Migra
# (ADR 0005). Started by make test-forge.
# Author: Ignacio Rodriguez Caro
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
MIGRA_COMPOSE_PROJECT=migra-forge-test-$$
export MIGRA_COMPOSE_PROJECT
# shellcheck source=forge/lib/forge.sh
. "$repo_root/forge/lib/forge.sh"
work=$repo_root/.data/forge/$MIGRA_COMPOSE_PROJECT
trap stop_forge EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM

# fail <why>: ends the test.
fail() { echo "FAIL $1"; exit 1; }
# same <what> <expected> <actual>: compares two texts.
same() { [ "$2" = "$3" ] || fail "$1: expected '$2', got '$3'"; echo "ok   $1"; }

# request <step> <base> <warnings>: writes the request of core for a pull request.
request() {
    printf 'run=0000abcd-0000-0000-0000-000000000000\ntarget=app\nstep=%s\nattempt=1\nbase=%s\nwarnings=%s\n' "$1" "$2" "$3"
}

mkdir -p "$work/code/target" "$work/step/task"
printf 'class A {}\n' >"$work/code/A.java"
printf 'built\n' >"$work/code/target/A.class"
printf '{"title": "The first step"}\n' >"$work/step/task/task.json"
printf 'tests.before 3\ntests.run 3\n' >"$work/facts"

start_forge
forge_accounts
same "nobody else can read the tokens" "600 600" \
    "$(stat -c %a "$work/migra.token" "$work/maintainer.token" | paste -sd " " -)"
forge_api maintainer -- repository app migra
forge_push maintainer "$work/code" maintainer/app - main "Legacy application" 2020-01-01T00:00:00Z
forge_api maintainer -- protect app migra

request first - - >"$work/request"
printf 'class A { int one; }\n' >"$work/code/A.java"
first=$(sh "$repo_root/forge/publish.sh" "$work/step" "$work/code" "$work/facts" "$work/request")
same "a step opens a pull request" 1 "$first"
same "a second try finds the same one" 1 \
    "$(sh "$repo_root/forge/publish.sh" "$work/step" "$work/code" "$work/facts" "$work/request")"
request second first cves >"$work/request"
printf 'class A { int one, two; }\n' >"$work/code/A.java"
second=$(sh "$repo_root/forge/publish.sh" "$work/step" "$work/code" "$work/facts" "$work/request")
same "the next step opens another one" 2 "$second"

# api <path>: reads something as the owner.
api() { docker exec "$forge_container" curl -fsS -H "Authorization: token $(cat "$work/maintainer.token")" "http://localhost:3000/api/v1/repos/maintainer/app$1"; }
files=$(api /pulls/2/files)
same "it only shows its own change" 1 "$(echo "$files" | grep -o '"filename"' | wc -l)"
api /pulls/2 | grep -q '"label":"migra/0000abcd/first"' || fail "the second pull request is not on top of the first"
echo "ok   it is on top of the first one"
api /pulls/2 | grep -q 'Look at this first' || fail "the warning is not in the report"
echo "ok   its report starts with the warning"

if forge_push migra "$work/code" maintainer/app main main "Straight to main" 2020-01-02T00:00:00Z >"$work/push.log" 2>&1; then
    fail "migra could push to main"
fi
echo "ok   migra cannot push to main"
docker run --rm --network "$forge_container" --read-only --user "$(id -u):$(id -g)" --cap-drop ALL \
    --security-opt no-new-privileges -e "GITEA_URL=$forge_url" -v "$work/migra.token:/tokens/migra:ro" \
    -v "$work/maintainer.token:/tokens/maintainer:ro" -v "$repo_root/forge:/forge:ro" "$PYTHON_IMAGE" \
    python -B /forge/tests/rights.py app "$first" "$second"
echo "forge: every check passed"
