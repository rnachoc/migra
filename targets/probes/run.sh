#!/usr/bin/env sh
# Runs the trap probes: the legacy side on JDK 8, the modern side on JDK 25, both against a throwaway PostgreSQL.
# Author: Ignacio Rodriguez Caro
# Usage: targets/probes/run.sh [legacy|modern|all]   (through make, which loads versions.env)
set -eu

repo_root=$(cd "$(dirname "$0")/../.." && pwd)
probes="$repo_root/targets/probes"
side=${1:-all}
m2=${PROBES_M2:-$repo_root/.data/m2}
run_id="migra-probes-$$"
network="$run_id"
db="$run_id-pg"
# Local, throwaway password for a container that lives only for this run.
password=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')

: "${MAVEN_JDK8_IMAGE:?run through make}" "${MAVEN_JDK25_IMAGE:?}" "${POSTGRES_IMAGE:?}"

# Runs at every end of this script: removes the database and the network.
cleanup() {
    docker rm -fv "$db" >/dev/null 2>&1 || true
    docker network rm "$network" >/dev/null 2>&1 || true
}
trap cleanup EXIT INT TERM

mkdir -p "$m2"
docker network create "$network" >/dev/null
docker run -d --name "$db" --network "$network" -e POSTGRES_PASSWORD="$password" -e POSTGRES_DB=probes \
    "$POSTGRES_IMAGE" >/dev/null
i=0
until docker exec "$db" pg_isready -U postgres -d probes -q; do
    i=$((i + 1)); [ "$i" -lt 60 ] || { echo "postgres did not start"; exit 1; }; sleep 1
done
# pg_isready answers during the init restart; wait for a real query.
until docker exec "$db" psql -U postgres -d probes -qtc 'select 1' >/dev/null 2>&1; do sleep 1; done

# run_side <legacy|modern> <image>: runs the probes of one side with Maven.
run_side() {
    name=$1 image=$2
    echo "trap probes: $name"
    docker run --rm --network "$network" --user "$(id -u):$(id -g)" -e HOME=/tmp \
        -e PROBE_DB_URL="jdbc:postgresql://$db:5432/probes" -e PROBE_DB_USER=postgres -e PROBE_DB_PASSWORD="$password" \
        -v "$probes:/probes" -v "$m2:/m2" -w "/probes/$name" \
        "$image" mvn -B -ntp -Dmaven.repo.local=/m2 verify
}

case "$side" in
    legacy) run_side legacy "$MAVEN_JDK8_IMAGE" ;;
    modern) run_side modern "$MAVEN_JDK25_IMAGE" ;;
    all) run_side legacy "$MAVEN_JDK8_IMAGE"; run_side modern "$MAVEN_JDK25_IMAGE" ;;
    *) echo "usage: $0 [legacy|modern|all]"; exit 2 ;;
esac
