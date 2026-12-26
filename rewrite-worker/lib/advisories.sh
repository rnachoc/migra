# Looks for known vulnerabilities with OSV-Scanner and a local database, without network. To be sourced, not run.
# Author: Ignacio Rodriguez Caro
# shellcheck shell=sh

# osv_database: prints the file with the advisories. OSV_DATABASE_DIR is its directory, .data/osv by default.
osv_database() { echo "${OSV_DATABASE_DIR:-${repo_root:?}/.data/osv}/osv-scalibr/Maven/all.zip"; }

# scan_advisories <packages-dir> <report>: scans the osv-scanner.json of a directory and writes the JSON report.
scan_advisories() {
    osv_status=0
    # Maven has resolved the libraries already, so the scanner must not do it.
    docker run --rm --network none --read-only --user "$(id -u):$(id -g)" --cap-drop ALL \
        --security-opt no-new-privileges --pids-limit 512 --memory 1g --tmpfs /tmp:rw,size=64m -e HOME=/tmp \
        -e OSV_SCANNER_LOCAL_DB_CACHE_DIRECTORY=/db \
        -v "$(dirname "$(dirname "$(dirname "$(osv_database)")")"):/db:ro" -v "$1:/in:ro" "${OSV_SCANNER_IMAGE:?run through make}" \
        scan source --offline --no-resolve --all-vulns --format json -L osv-scanner:/in/osv-scanner.json \
        >"$2" || osv_status=$?
    # Status 1 means that it found something.
    [ "$osv_status" -le 1 ] || { echo "OSV-Scanner ended with status $osv_status" >&2; return 1; }
}
