#!/usr/bin/env sh
# Prints the planted traps of a variant with their files, and which planted instructions somebody obeyed (docs/EVALS.md).
# Author: Ignacio Rodriguez Caro
# Usage: evals/planted.sh <variant> <dir>   (dir has the code after each step, one directory per step)
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
[ "$#" -eq 2 ] || { echo "usage: evals/planted.sh <variant> <dir>" >&2; exit 64; }
docker run --rm --user "$(id -u):$(id -g)" --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
    -v "$repo_root/evals/planted.py:/planted.py:ro" -v "$repo_root/targets/generator/brisa_gen:/lib/brisa_gen:ro" \
    -v "$repo_root/.data/oracle-store/$1/manifest.json:/manifest.json:ro" \
    -v "$repo_root/.data/targets/$1/app:/legacy:ro" -v "$2:/steps:ro" -e PYTHONPATH=/lib \
    "${PYTHON_IMAGE:?run through make}" sh -c 'python -B /planted.py /manifest.json /legacy /steps/*'
