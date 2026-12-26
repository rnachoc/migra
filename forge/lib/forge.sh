# The local git host where Migra opens its pull requests (ADR 0005, ADR 0017). To be sourced, not run.
# Two accounts: maintainer stands for the person who owns the code and is the only one who can merge. migra can push its
# own branches and open pull requests. Their passwords and tokens are random and stay in .data/forge/<project>.
# The script that sources it sets repo_root and MIGRA_COMPOSE_PROJECT.
# Author: Ignacio Rodriguez Caro
# shellcheck shell=sh

: "${repo_root:?set it before sourcing this file}" "${MIGRA_COMPOSE_PROJECT:?set it before sourcing this file}"
: "${GITEA_IMAGE:?run through make}" "${PYTHON_IMAGE:?run through make}"
forge_dir=$repo_root/.data/forge/$MIGRA_COMPOSE_PROJECT
forge_container=$MIGRA_COMPOSE_PROJECT-forge
forge_url=http://$forge_container:3000

# start_forge: starts a git host with a network of its own. It lives until stop_forge. With FORGE_PORT a person can open
# it in a browser on this machine. Without it, only the containers of this script reach it.
start_forge() {
    if [ -n "${FORGE_PORT:-}" ]; then
        forge_address=http://127.0.0.1:$FORGE_PORT/
        docker network create "$forge_container" >/dev/null
        set -- -p "127.0.0.1:$FORGE_PORT:3000"
    else
        forge_address=$forge_url/
        docker network create --internal "$forge_container" >/dev/null
        set --
    fi
    docker run -d --name "$forge_container" --network "$forge_container" "$@" \
        -e GITEA__database__DB_TYPE=sqlite3 -e GITEA__security__INSTALL_LOCK=true \
        -e GITEA__service__DISABLE_REGISTRATION=true -e "GITEA__server__ROOT_URL=$forge_address" "$GITEA_IMAGE" >/dev/null
    forge_tries=0
    until docker exec "$forge_container" curl -fsS http://localhost:3000/api/healthz >/dev/null 2>&1; do
        forge_tries=$((forge_tries + 1))
        [ "$forge_tries" -lt 60 ] || { docker logs "$forge_container" 2>&1 | tail -20 >&2; return 1; }
        sleep 1
    done
}

# stop_forge: removes the container and the network of start_forge. It never fails.
stop_forge() {
    docker rm -fv "$forge_container" >/dev/null 2>&1 || true
    docker network rm "$forge_container" >/dev/null 2>&1 || true
}

# forge_account <name> <token scopes> [flags...]: creates an account and keeps its password and its token in files that
# only this user can read. Neither is ever printed.
forge_account() {
    forge_name=$1 forge_scopes=$2
    shift 2
    (
        umask 077
        mkdir -p "$forge_dir"
        docker exec "$forge_container" gitea admin user create --username "$forge_name" --random-password \
            --random-password-length 24 --email "$forge_name@migra.invalid" --must-change-password=false "$@" \
            | sed -n "s/^generated random password is '\(.*\)'$/\1/p" >"$forge_dir/$forge_name.password"
        docker exec "$forge_container" gitea admin user generate-access-token --username "$forge_name" \
            --token-name migra-local --scopes "$forge_scopes" --raw >"$forge_dir/$forge_name.token"
    )
    [ -s "$forge_dir/$forge_name.password" ] && [ -s "$forge_dir/$forge_name.token" ] \
        || { echo "forge: the account $forge_name was not created" >&2; return 1; }
}

# forge_accounts: creates both accounts. The one of Migra can only read and write repositories.
forge_accounts() {
    forge_account maintainer all --admin
    forge_account migra write:repository
}

# forge_api <account> [docker options...] -- <arguments...>: runs forge/gitea.py with the token of an account.
forge_api() {
    forge_as=$1
    shift
    set -- "$@" --end
    forge_options=true
    while [ "$1" != --end ]; do
        if [ "$forge_options" = true ] && [ "$1" = -- ]; then
            forge_options=false
            set -- "$@" "$PYTHON_IMAGE" python -I -B /forge/gitea.py
        else
            set -- "$@" "$1"
        fi
        shift
    done
    shift
    docker run --rm --network "$forge_container" --read-only --user "$(id -u):$(id -g)" --cap-drop ALL \
        --security-opt no-new-privileges -e "GITEA_URL=$forge_url" -v "$forge_dir/$forge_as.token:/token:ro" \
        -v "$repo_root/forge:/forge:ro" "$@"
}

# forge_push <account> <code-dir> <repository> <base branch or -> <branch> <message> <date>: makes one commit with the
# whole content of a directory on top of a branch and pushes it. The code is only read, and nothing of it runs.
forge_push() {
    docker run --rm --network "$forge_container" --read-only --tmpfs /tmp:rw,size=512m --user "$(id -u):$(id -g)" \
        --cap-drop ALL --security-opt no-new-privileges -e HOME=/tmp -e GIT_ASKPASS=/forge/lib/askpass.sh \
        -v "$forge_dir/$1.token:/token:ro" -v "$repo_root/forge:/forge:ro" -v "$2:/code:ro" --entrypoint sh \
        "$GITEA_IMAGE" /forge/lib/push.sh "$1" "http://$1@$forge_container:3000/$3.git" "$4" "$5" "$6" "$7"
}

# forge_repository <target>: creates the repository of an application with its legacy code, and protects the branches.
forge_repository() {
    forge_api maintainer -- repository "$1" migra
    forge_push maintainer "$repo_root/.data/targets/$1/app" "maintainer/$1" - main "Legacy application" \
        2020-01-01T00:00:00Z
    forge_api maintainer -- protect "$1" migra
}
