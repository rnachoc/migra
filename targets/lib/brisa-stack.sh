# Starts and stops one generated Brisa Pedidos with its database and its stock service. To be sourced, not run.
# Everything runs in a throwaway internal network with no route out, whose name is the id of the run.
# Author: Ignacio Rodriguez Caro
# shellcheck shell=sh

# read_env <file> <name>: prints one value of an app.env. The file is read, never sourced.
read_env() { sed -n "s/^$2=//p" "$1"; }

# check_jvm_args <flags>: accepts only -D flags with plain names and values.
check_jvm_args() {
    # grep looks at one line at a time, so a second line would go through without a check.
    [ "$(printf '%s' "$1" | wc -l)" -eq 0 ] || { echo "JVM flags in more than one line"; return 2; }
    printf '%s' "$1" | grep -Eq '^(-D[A-Za-z0-9.]+=[A-Za-z0-9.,-]+)( -D[A-Za-z0-9.]+=[A-Za-z0-9.,-]+)*$' \
        || { echo "bad JVM flags"; return 2; }
}

# start_stack <run-id> <app-dir> <env-dir> [more JVM flags] [overrides-dir]: leaves the app at http://app:8080 in the
# network <run-id>. The files in overrides-dir win over those of the application. It runs on APP_IMAGE, JDK 8 by default.
start_stack() {
    web_module=$(read_env "$3/app.env" WEB_MODULE)
    main_class=$(read_env "$3/app.env" MAIN_CLASS)
    jvm_args=$(read_env "$3/app.env" JVM_ARGS)
    case "$web_module" in ''|*[!a-z0-9-]*) echo "bad WEB_MODULE in app.env"; return 2 ;; esac
    case "$main_class" in ''|*[!A-Za-z0-9.]*) echo "bad MAIN_CLASS in app.env"; return 2 ;; esac
    [ -z "${4:-}" ] || jvm_args="$jvm_args $4"
    check_jvm_args "$jvm_args" || return 2
    overrides=${5:-$3}
    password=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')

    docker network create --internal "$1" >/dev/null
    # The application opens a connection for every request. With the usual 4096 rounds, the login takes most of its time.
    docker run -d --name "$1-pg" --network "$1" --network-alias pg \
        -e POSTGRES_INITDB_ARGS="-c scram_iterations=1" \
        -e POSTGRES_USER=brisa -e POSTGRES_PASSWORD="$password" -e POSTGRES_DB=brisa "$POSTGRES_IMAGE" >/dev/null
    docker run -d --name "$1-stub" --network "$1" --network-alias stub --user "$(id -u):$(id -g)" \
        --read-only --tmpfs /tmp:rw,size=256m --cap-drop ALL --security-opt no-new-privileges \
        --pids-limit 512 --memory 2g \
        -v "$3/stock-stub:/stub:ro" -w /tmp "$MAVEN_JDK8_IMAGE" \
        sh -c 'cp /stub/*.java . && javac -d . *.java && exec java -cp . StockStub' >/dev/null

    i=0
    until docker exec "$1-pg" psql -h 127.0.0.1 -U brisa -d brisa -qtc 'select 1' >/dev/null 2>&1; do
        i=$((i + 1)); [ "$i" -lt 60 ] || { echo "postgres did not start"; return 1; }; sleep 1
    done
    i=0
    until docker logs "$1-stub" 2>&1 | grep -q "stock stub ready"; do
        i=$((i + 1)); [ "$i" -lt 60 ] || { echo "stock stub did not start"; docker logs "$1-stub"; return 1; }; sleep 1
    done

    lib="/app/$web_module/target"
    # The flags are a list with spaces, checked above, so they are left unquoted on purpose.
    # shellcheck disable=SC2086
    docker run -d --name "$1-app" --network "$1" --network-alias app --user "$(id -u):$(id -g)" \
        --read-only --tmpfs /tmp:rw,size=256m --cap-drop ALL --security-opt no-new-privileges \
        --pids-limit 512 --memory 2g \
        -v "$2:/app:ro" -v "$overrides:/overrides:ro" "${APP_IMAGE:-$MAVEN_JDK8_IMAGE}" \
        java $jvm_args -Dbrisa.http.host=0.0.0.0 -Dbrisa.http.port=8080 \
        -Dbrisa.jdbc.url=jdbc:postgresql://pg:5432/brisa -Dbrisa.jdbc.user=brisa -Dbrisa.jdbc.password="$password" \
        -Dbrisa.db.init=true -Dbrisa.stock.url=http://stub:8091/stock -Dbrisa.stock.plain-url=http://stub:8092/stock \
        -cp "/overrides:$lib/$web_module-3.4.0-SNAPSHOT.jar:$lib/lib/*" "$main_class" >/dev/null
}

# stop_stack <run-id>: removes the containers and the network. It never fails.
stop_stack() {
    for c in app stub pg; do docker rm -fv "$1-$c" >/dev/null 2>&1 || true; done
    docker network rm "$1" >/dev/null 2>&1 || true
}
