#!/bin/sh
# Commits a directory on top of a branch and pushes it. Runs inside the container of forge_push (forge.sh).
# The same content, message and date give the same commit, so a second try pushes nothing new.
# Author: Ignacio Rodriguez Caro
# Usage: push.sh <account> <url> <base branch or -> <branch> <message> <date>
set -eu

account=$1 url=$2 base=$3 branch=$4 message=$5 date=$6
# The repository lives in memory. Hooks and settings that came with the code are never read.
export GIT_DIR=/tmp/repository GIT_WORK_TREE=/code GIT_CONFIG_NOSYSTEM=1 GIT_TERMINAL_PROMPT=0
git init -q -b work
git config core.hooksPath /dev/null
git config core.autocrlf false
git config user.name "$account"
git config user.email "$account@migra.invalid"
if [ "$base" != - ]; then
    git fetch -q --depth 1 "$url" "refs/heads/$base"
    git update-ref refs/heads/work FETCH_HEAD
fi
cd /code
# What a build leaves is not part of the change. The rest goes in, also if a .gitignore of the application names it.
git add -A -f -- . ':(exclude,glob)**/target/**'
GIT_AUTHOR_DATE=$date GIT_COMMITTER_DATE=$date git commit -q --allow-empty --no-verify -m "$message"
git push -q "$url" "HEAD:refs/heads/$branch"
