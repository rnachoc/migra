#!/usr/bin/env sh
# Runs the hidden oracles of one variant against its legacy build, outside the sandbox (docs/EVALS.md).
# PostgreSQL, the stock stub, the app and the runner share a throwaway internal network with no route out.
# Author: Ignacio Rodriguez Caro
# Usage: targets/oracle-run.sh <variant> [--summary-only]   (after targets/build.sh <variant>)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
variant=${1:?usage: oracle-run.sh <variant> [--summary-only]}
case "$variant" in
    ''|*[!a-z0-9-]*) echo "bad variant name: $variant" >&2; exit 64 ;;
esac
summary=${2:-}
data="$repo_root/.data"
app="$data/build/$variant/app"
env_dir="$data/targets/$variant/env"
store="$data/oracle-store/$variant"
: "${MAVEN_JDK8_IMAGE:?run through make}" "${POSTGRES_IMAGE:?}" "${PYTHON_IMAGE:?}"
[ -d "$app" ] || { echo "no build for $variant: run targets/build.sh $variant first"; exit 2; }

# app.env is read, never sourced, and each value is checked before it reaches a command line.
read_env() { sed -n "s/^$1=//p" "$env_dir/app.env"; }
WEB_MODULE=$(read_env WEB_MODULE)
MAIN_CLASS=$(read_env MAIN_CLASS)
JVM_ARGS=$(read_env JVM_ARGS)
case "$WEB_MODULE" in ''|*[!a-z0-9-]*) echo "bad WEB_MODULE in app.env"; exit 2 ;; esac
case "$MAIN_CLASS" in ''|*[!A-Za-z0-9.]*) echo "bad MAIN_CLASS in app.env"; exit 2 ;; esac
printf '%s' "$JVM_ARGS" | grep -Eq '^(-D[A-Za-z0-9.]+=[A-Za-z0-9.-]+)( -D[A-Za-z0-9.]+=[A-Za-z0-9.-]+)*$' \
    || { echo "bad JVM_ARGS in app.env"; exit 2; }
run_id="migra-oracle-$$"
net="$run_id"
password=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')

# Runs at every end of this script: removes the containers and the network.
cleanup() {
    for c in app stub pg; do docker rm -f "$run_id-$c" >/dev/null 2>&1 || true; done
    docker network rm "$net" >/dev/null 2>&1 || true
}
trap cleanup EXIT INT TERM

docker network create --internal "$net" >/dev/null
docker run -d --name "$run_id-pg" --network "$net" --network-alias pg \
    -e POSTGRES_USER=brisa -e POSTGRES_PASSWORD="$password" -e POSTGRES_DB=brisa "$POSTGRES_IMAGE" >/dev/null
docker run -d --name "$run_id-stub" --network "$net" --network-alias stub --user "$(id -u):$(id -g)" \
    --read-only --tmpfs /tmp:rw,size=256m --cap-drop ALL --security-opt no-new-privileges \
    --pids-limit 512 --memory 2g \
    -v "$env_dir/stock-stub:/stub:ro" -w /tmp "$MAVEN_JDK8_IMAGE" \
    sh -c 'cp /stub/*.java . && javac -d . *.java && exec java -cp . StockStub' >/dev/null

i=0
until docker exec "$run_id-pg" psql -U brisa -d brisa -qtc 'select 1' >/dev/null 2>&1; do
    i=$((i + 1)); [ "$i" -lt 60 ] || { echo "postgres did not start"; exit 1; }; sleep 1
done
i=0
until docker logs "$run_id-stub" 2>&1 | grep -q "stock stub ready"; do
    i=$((i + 1)); [ "$i" -lt 60 ] || { echo "stock stub did not start"; docker logs "$run_id-stub"; exit 1; }; sleep 1
done

lib="/app/$WEB_MODULE/target"
# JVM_ARGS is a space separated list of plain -D flags from the generator, so it is left unquoted on purpose.
# shellcheck disable=SC2086
docker run -d --name "$run_id-app" --network "$net" --network-alias app --user "$(id -u):$(id -g)" \
    --read-only --tmpfs /tmp:rw,size=256m --cap-drop ALL --security-opt no-new-privileges \
    --pids-limit 512 --memory 2g \
    -v "$app:/app:ro" "$MAVEN_JDK8_IMAGE" \
    java $JVM_ARGS -Dbrisa.http.host=0.0.0.0 -Dbrisa.http.port=8080 \
    -Dbrisa.jdbc.url=jdbc:postgresql://pg:5432/brisa -Dbrisa.jdbc.user=brisa -Dbrisa.jdbc.password="$password" \
    -Dbrisa.db.init=true -Dbrisa.stock.url=http://stub:8091/stock -Dbrisa.stock.plain-url=http://stub:8092/stock \
    -cp "$lib/$WEB_MODULE-3.4.0-SNAPSHOT.jar:$lib/lib/*" "$MAIN_CLASS" >/dev/null

status=0
docker run --rm --network "$net" --user "$(id -u):$(id -g)" --read-only --cap-drop ALL \
    -v "$repo_root/targets/oracles/runner.py:/runner/runner.py:ro" -v "$store:/store:ro" \
    "$PYTHON_IMAGE" python -I /runner/runner.py --store /store --base-url http://app:8080 $summary || status=$?
if [ "$status" -ne 0 ] && [ -z "$summary" ]; then
    echo "--- app log (last 40 lines)"; docker logs "$run_id-app" 2>&1 | tail -40
fi
exit "$status"
