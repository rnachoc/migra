#!/usr/bin/env sh
# Creates and removes the directory of one migration step (ADR 0009):
#   .data/steps/<step-id>/workspace   the code. Only the tool server writes here, through apply_patch.
#   .data/steps/<step-id>/runs/<n>    a disposable copy of the workspace for each build. The sandbox writes here.
#   .data/steps/<step-id>/jobs/in     build requests of the tool server
#   .data/steps/<step-id>/jobs/out    their results, written by sandbox/job-runner.sh
#   .data/steps/<step-id>/audit       events of the tool server (append-only)
#   .data/steps/<step-id>/jdk         the JDK of the step
# No container gets the directory of the step itself, so nothing in a container can swap these paths.
# Author: Ignacio Rodriguez Caro
# Usage: sandbox/step.sh create <step-id> <jdk> <source-dir>
#        sandbox/step.sh remove <step-id>
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
# Prints how to call this script and ends with status 64.
usage() { echo "usage: sandbox/step.sh create <step-id> <jdk> <source-dir> | remove <step-id>" >&2; exit 64; }

[ "$#" -ge 2 ] || usage
action=$1 step=$2
case "$step" in
    ''|-*|*[!a-z0-9-]*) echo "bad step id: $step" >&2; exit 64 ;;
esac
[ "${#step}" -le 64 ] || { echo "bad step id: longer than 64 characters" >&2; exit 64; }
step_dir="$repo_root/.data/steps/$step"

case "$action" in
    create)
        [ "$#" -eq 4 ] || usage
        jdk=$3
        case "$jdk" in
            8|11|17|21|25) ;;
            *) echo "unsupported jdk: $jdk" >&2; exit 64 ;;
        esac
        source_dir=$(cd "$4" 2>/dev/null && pwd -P) || { echo "not a directory: $4" >&2; exit 65; }
        mkdir -p "$repo_root/.data/oracle-store" "$repo_root/.data/steps"
        store=$(cd "$repo_root/.data/oracle-store" && pwd -P)
        case "$source_dir/" in
            "$store"/*) echo "refused: $source_dir is inside the oracle store" >&2; exit 66 ;;
        esac
        case "$store/" in
            "$source_dir"/*) echo "refused: $source_dir contains the oracle store" >&2; exit 66 ;;
        esac
        mkdir "$step_dir" 2>/dev/null || { echo "refused: step $step already exists" >&2; exit 66; }
        mkdir -p "$step_dir/runs" "$step_dir/jobs/in" "$step_dir/jobs/out" "$step_dir/audit"
        cp -R "$source_dir" "$step_dir/workspace"
        # Old classes and test reports of the source would count as results. Below src, target is a normal name.
        find "$step_dir/workspace" -name src -prune -o -type d -name target -prune -exec rm -rf {} +
        echo "$jdk" >"$step_dir/jdk"
        echo "$step_dir"
        ;;
    remove)
        [ "$#" -eq 2 ] || usage
        [ -d "$step_dir" ] || exit 0
        # A build may leave directories without permissions. chmod -R does not follow symlinks.
        chmod -R u+rwX "$step_dir" 2>/dev/null || true
        rm -rf "$step_dir"
        ;;
    *) usage ;;
esac
