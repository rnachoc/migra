#!/usr/bin/env sh
# Checks the audit log in PostgreSQL with a program that has no code in common with core (ADR 0015).
# Author: Ignacio Rodriguez Caro
# Usage: core/verify-audit.sh <postgres-container> [seq:hash ...]
#   seq:hash   an end of the log that is known from another place, such as an event in Kafka. Without one, entries that
#              were cut from the end go unnoticed.
# Exit status: 0 the log is complete, 1 it is not.
set -eu

core_dir=$(cd "$(dirname "$0")" && pwd)
[ "$#" -ge 1 ] || { echo "usage: core/verify-audit.sh <postgres-container> [seq:hash ...]" >&2; exit 64; }
postgres=$1
shift
: "${PYTHON_IMAGE:?run through make}"
export_file=$(mktemp)
trap 'rm -f "$export_file"' EXIT
docker exec "$postgres" psql -U migra -d migra -v ON_ERROR_STOP=1 -AtXq \
    -c 'SELECT row_to_json(a) FROM audit_log a ORDER BY seq' >"$export_file"
docker run --rm -i --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
    -v "$core_dir/audit:/audit:ro" "$PYTHON_IMAGE" python -I -B /audit/verify_audit.py "$@" <"$export_file"
