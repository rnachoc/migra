# Starts Grafana with the dashboard of Migra on the database of a run. To be sourced, not run.
# Author: Ignacio Rodriguez Caro
# shellcheck shell=sh

: "${repo_root:?set it before sourcing this file}" "${LGTM_IMAGE:?run through make}"

# start_dashboards <name> [docker run options...]: gives the account of the dashboards a new password and starts Grafana
# on the network <name>, where the database of start_services is. Only Grafana, not the rest of the image.
# Everybody is a viewer, and there is no other account.
start_dashboards() {
    dashboards=$1
    shift
    MIGRA_READER_PASSWORD=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')
    export MIGRA_READER_PASSWORD
    { echo "\\set password $MIGRA_READER_PASSWORD"; cat "$repo_root/core/dashboards/reader.sql"; } \
        | docker exec -i "$dashboards-postgres" psql -U migra -d migra -qX -v ON_ERROR_STOP=1 >/dev/null
    docker run -d --name "$dashboards-grafana" --network "$dashboards" --user "$(id -u):$(id -g)" --read-only --tmpfs \
        /tmp --cap-drop ALL --security-opt no-new-privileges --memory 512m "$@" -e MIGRA_READER_PASSWORD \
        -e GF_PATHS_DATA=/tmp/data -e GF_PATHS_LOGS=/tmp/logs -e GF_PATHS_PLUGINS=/tmp/plugins \
        -e GF_PATHS_PROVISIONING=/migra-provisioning -e GF_PLUGINS_PREINSTALL_DISABLED=true \
        -e GF_AUTH_ANONYMOUS_ENABLED=true -e GF_AUTH_ANONYMOUS_ORG_ROLE=Viewer -e GF_AUTH_DISABLE_LOGIN_FORM=true \
        -e GF_AUTH_BASIC_ENABLED=false -e GF_SECURITY_DISABLE_INITIAL_ADMIN_CREATION=true \
        -e GF_ANALYTICS_REPORTING_ENABLED=false -e GF_ANALYTICS_CHECK_FOR_UPDATES=false \
        -e GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES=false -e GF_NEWS_NEWS_FEED_ENABLED=false \
        -v "$repo_root/core/dashboards/provisioning:/migra-provisioning:ro" \
        -v "$repo_root/core/dashboards/migra.json:/migra-dashboards/migra.json:ro" \
        --no-healthcheck -w /otel-lgtm/grafana --entrypoint ./bin/grafana "$LGTM_IMAGE" server >/dev/null
    unset MIGRA_READER_PASSWORD
    wait_for "$dashboards-grafana" curl -fsS http://localhost:3000/api/health
}

# stop_dashboards <name>: removes Grafana. It never fails.
stop_dashboards() { docker rm -fv "$1-grafana" >/dev/null 2>&1 || true; }
