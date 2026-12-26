#!/usr/bin/env sh
# Downloads the two open source targets at their pinned commits into .data/targets/<name>/app (ADR 0001, section 5).
# git checks that the content is the one of the commit, so the pin in versions.env is enough.
# Author: Ignacio Rodriguez Caro
# Usage: targets/fetch-oss.sh   (run through make)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
: "${MAVEN_JDK8_IMAGE:?run through make}" "${PETCLINIC_COMMIT:?}" "${JPETSTORE_COMMIT:?}"

# fetch <name> <repository> <commit>: downloads one tree, unless it is there already.
fetch() {
    target="$repo_root/.data/targets/$1"
    if [ "$(cat "$target/commit" 2>/dev/null)" = "$3" ]; then
        echo "fetch $1: already at $3"
        return 0
    fi
    rm -rf "$target"
    mkdir -p "$target/app"
    docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp -v "$target/app:/app" -w /app "$MAVEN_JDK8_IMAGE" \
        sh -ec 'git init -q . && git fetch -q --depth 1 "$1" "$2" && git checkout -q FETCH_HEAD && rm -rf .git' \
        fetch "https://github.com/$2.git" "$3"
    echo "$3" >"$target/commit"
    echo "fetch $1: $3"
}

fetch petclinic spring-petclinic/spring-framework-petclinic "$PETCLINIC_COMMIT"
fetch jpetstore mybatis/jpetstore-6 "$JPETSTORE_COMMIT"
