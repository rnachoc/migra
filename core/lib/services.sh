# Starts PostgreSQL, Kafka and Temporal for a test of core, on a network of their own. To be sourced, not run.
# Author: Ignacio Rodriguez Caro
# shellcheck shell=sh

: "${POSTGRES_IMAGE:?run through make}" "${KAFKA_IMAGE:?run through make}" "${TEMPORAL_IMAGE:?run through make}"

# start_services <name>: starts the three on the network <name> and waits for them. Sets db_password and core_env, the
# options of docker run that tell core where they are.
start_services() {
    services=$1
    db_password=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')
    docker network create "$services" >/dev/null
    docker run -d --name "$services-postgres" --network "$services" --network-alias postgres --tmpfs /var/lib/postgresql \
        -e POSTGRES_USER=migra -e POSTGRES_PASSWORD="$db_password" -e POSTGRES_DB=migra "$POSTGRES_IMAGE" >/dev/null
    start_kafka "$services"
    docker run -d --name "$services-temporal" --network "$services" --network-alias temporal "$TEMPORAL_IMAGE" \
        server start-dev --ip 0.0.0.0 --headless --namespace migra >/dev/null
    # The server that prepares a new database only listens on the socket, so ask over TCP.
    wait_for "$services-postgres" pg_isready -q -h 127.0.0.1 -U migra -d migra
    wait_for "$services-temporal" temporal operator cluster health --address 127.0.0.1:7233
    wait_for_kafka "$services"
    # shellcheck disable=SC2034
    core_env="-e MIGRA_DB_URL=jdbc:postgresql://postgres:5432/migra -e MIGRA_DB_USER=migra
        -e MIGRA_DB_PASSWORD=$db_password -e MIGRA_KAFKA=kafka:9092 -e MIGRA_TEMPORAL=temporal:7233"
}

# start_kafka <name>: starts only Kafka on the network <name>, without waiting.
start_kafka() {
    docker run -d --name "$1-kafka" --network "$1" --network-alias kafka \
        -e KAFKA_NODE_ID=1 -e KAFKA_PROCESS_ROLES=broker,controller -e KAFKA_CONTROLLER_LISTENER_NAMES=CONTROLLER \
        -e KAFKA_LISTENERS=PLAINTEXT://:9092,CONTROLLER://:9093 -e KAFKA_ADVERTISED_LISTENERS=PLAINTEXT://kafka:9092 \
        -e KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT \
        -e KAFKA_CONTROLLER_QUORUM_VOTERS=1@localhost:9093 -e KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR=1 \
        -e KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS=0 -e KAFKA_AUTO_CREATE_TOPICS_ENABLE=false "$KAFKA_IMAGE" >/dev/null
}

# wait_for_kafka <name>: waits until it answers.
wait_for_kafka() { wait_for "$1-kafka" /opt/kafka/bin/kafka-broker-api-versions.sh --bootstrap-server kafka:9092; }

# wait_for <container> <command...>: repeats a command in a container until it works.
wait_for() {
    waiting=$1 tries=0
    shift
    until docker exec "$waiting" "$@" >/dev/null 2>&1; do
        tries=$((tries + 1))
        [ "$tries" -lt 60 ] || { docker logs "$waiting" 2>&1 | tail -20; echo "$waiting did not start" >&2; exit 1; }
        sleep 1
    done
}

# stop_services <name>: removes them. It never fails.
stop_services() {
    docker rm -fv "$1-postgres" "$1-kafka" "$1-temporal" >/dev/null 2>&1 || true
    docker network rm "$1" >/dev/null 2>&1 || true
}
