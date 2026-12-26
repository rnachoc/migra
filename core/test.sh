#!/usr/bin/env sh
# Runs every test of core with a real PostgreSQL, Kafka and Temporal. Then it checks the audit log that the tests left,
# changes it in the database as an administrator could, and checks that the verifier notices.
# Author: Ignacio Rodriguez Caro
# Usage: core/test.sh <maven-repository>   (through make test-core)
set -eu

core_dir=$(cd "$(dirname "$0")" && pwd)
m2=${1:?usage: core/test.sh <maven-repository>}
: "${MAVEN_JDK25_IMAGE:?run through make}"
# shellcheck source=core/lib/services.sh
. "$core_dir/lib/services.sh"

name=migra-core-test-$$
trap 'stop_services "$name"' EXIT
trap 'exit 130' HUP INT
trap 'exit 143' TERM
start_services "$name"
# The options are a list, so they are left unquoted on purpose.
# shellcheck disable=SC2086
docker run --rm --network "$name" --user "$(id -u):$(id -g)" -e HOME=/tmp $core_env -v "$core_dir:/workspace" \
    -v "$m2:/m2" -w /workspace "$MAVEN_JDK25_IMAGE" mvn -B -ntp -Dmaven.repo.local=/m2 verify

# sql <statement>: runs it as the owner of the database.
sql() { docker exec "$name-postgres" psql -U migra -d migra -v ON_ERROR_STOP=1 -AtXq -c "$1"; }

# expect <status> <what> [seq:hash]: runs the verifier and compares its status.
expect() {
    wanted=$1 what=$2
    shift 2
    status=0
    sh "$core_dir/verify-audit.sh" "$name-postgres" "$@" || status=$?
    [ "$status" -eq "$wanted" ] || { echo "FAIL $what: status $status, expected $wanted"; exit 1; }
    echo "ok   $what"
}

end=$(sql "SELECT seq || ':' || hash FROM audit_log ORDER BY seq DESC LIMIT 1")
expect 0 "the log that core wrote is complete" "$end"
sql 'ALTER TABLE audit_log DISABLE TRIGGER ALL; CREATE TABLE good AS SELECT * FROM audit_log' >/dev/null

# tampered <what> <statement> [seq:hash]: changes the log, expects the verifier to notice, and puts the log back.
tampered() {
    sql "$2" >/dev/null
    expect 1 "it notices $1" ${3:+"$3"}
    sql 'DELETE FROM audit_log; INSERT INTO audit_log SELECT * FROM good' >/dev/null
}
tampered "a changed decision" "UPDATE audit_log SET payload = replace(payload, 'ESCALATE', 'OPEN_PR') WHERE seq = 3"
tampered "a deleted entry" 'DELETE FROM audit_log WHERE seq = 2'
tampered "two entries in another order" \
    'UPDATE audit_log SET seq = -seq WHERE seq IN (2, 3); UPDATE audit_log SET seq = 5 + seq WHERE seq < 0'
tampered "entries cut from the end" 'DELETE FROM audit_log WHERE seq > 3' "$end"
expect 0 "the log is complete again" "$end"
echo "core: every check passed"
