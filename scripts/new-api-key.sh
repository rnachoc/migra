#!/usr/bin/env sh
# Makes an API key for core. The key goes to the terminal once and nowhere else. Core gets the second line (ADR 0015).
# Author: Ignacio Rodriguez Caro
# Usage: scripts/new-api-key.sh <name> <VIEWER|OPERATOR>
set -eu

[ "$#" -eq 2 ] || { echo "usage: scripts/new-api-key.sh <name> <VIEWER|OPERATOR>" >&2; exit 64; }
case "$1" in ''|*[!a-z0-9-]*) echo "a name has lowercase letters, digits and dashes" >&2; exit 64 ;; esac
case "$2" in VIEWER|OPERATOR) ;; *) echo "unknown role: $2" >&2; exit 64 ;; esac
key=$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')
echo "key, for the caller:        $key"
echo "entry, for MIGRA_API_KEYS:  $1:$2:$(printf %s "$key" | sha256sum | cut -d' ' -f1)"
