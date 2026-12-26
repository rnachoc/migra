#!/usr/bin/env sh
# Creates .env from .env.example with random local-only passwords. Never overwrites an existing .env.
# .env is ignored by git. ANTHROPIC_API_KEY stays empty: everything works keyless.
# Author: Ignacio Rodriguez Caro
set -eu

repo_root=$(cd "$(dirname "$0")/.." && pwd)
target="$repo_root/.env"

if [ -e "$target" ]; then
    echo ".env already exists, leaving it as it is"
    exit 0
fi

# Prints 32 random hex digits: a password.
random_hex() {
    od -An -N16 -tx1 /dev/urandom | tr -d ' \n'
}

umask 077
while IFS= read -r line || [ -n "$line" ]; do
    case "$line" in
        ANTHROPIC_API_KEY=*) echo "ANTHROPIC_API_KEY=" ;;
        *"=<placeholder-local-only>") echo "${line%%=*}=$(random_hex)" ;;
        *) echo "$line" ;;
    esac
done < "$repo_root/.env.example" > "$target"

echo ".env created with random local-only passwords"
