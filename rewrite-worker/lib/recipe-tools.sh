# What the scripts around the OpenRewrite recipes share. To be sourced, not run.
# Author: Ignacio Rodriguez Caro
# shellcheck shell=sh

: "${repo_root:?set it before sourcing this file}" "${MAVEN_JDK25_IMAGE:?run through make}"
: "${REWRITE_PLUGIN:?run through make}" "${REWRITE_RECIPES:?run through make}"

# How a run applies recipes. They need the types of the application, so it is compiled first. A module that does not
# compile must not stop them, because repairing the code is what they are for. The home directory has to be writable.
recipe_flags="-Duser.home=/tmp -Dmaven.compiler.failOnError=false -Drewrite.pomCacheEnabled=false"
recipe_flags="$recipe_flags -Drewrite.recipeArtifactCoordinates=$REWRITE_RECIPES -Drewrite.exportDatatables=true"

# How a run builds the application, and what the analyzer needs to know about it. Both plugins run on Java 8.
# shellcheck disable=SC2034
evidence_goals="org.apache.maven.plugins:maven-dependency-plugin:3.8.1:tree -DoutputType=json \
-DoutputFile=target/migra-tree.json org.apache.maven.plugins:maven-help-plugin:3.5.1:effective-pom \
-Doutput=target/migra-effective-pom.xml"

# worker <mount options...> -- <arguments...>: runs a command of rewrite-worker.jar in a container without network.
worker() {
    worker_jar=$repo_root/rewrite-worker/target/rewrite-worker.jar
    [ -f "$worker_jar" ] || { echo "the recipe runner is not built (run make analyzer)" >&2; return 65; }
    # Puts the mounts before the image, and what follows the two dashes after it.
    set -- "$@" --end
    worker_mounts=true
    while [ "$1" != --end ]; do
        if [ "$worker_mounts" = true ] && [ "$1" = -- ]; then
            worker_mounts=false
            set -- "$@" "$MAVEN_JDK25_IMAGE" java -jar /rewrite-worker.jar
        else
            set -- "$@" "$1"
        fi
        shift
    done
    shift
    docker run --rm --network none --read-only --user "$(id -u):$(id -g)" --cap-drop ALL \
        --security-opt no-new-privileges --pids-limit 512 --memory 1g --tmpfs /tmp:rw,size=64m -e HOME=/tmp \
        --entrypoint '' -v "$worker_jar:/rewrite-worker.jar:ro" "$@"
}
