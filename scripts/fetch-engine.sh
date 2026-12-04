#!/bin/sh
# Fetches the pinned engine source into engine/fcl (git-ignored). Reproducible: exact commit, shallow.
set -eu
cd "$(dirname "$0")/.."
. ./engine/FCL_PIN
rm -rf engine/fcl && mkdir -p engine/fcl && cd engine/fcl
git init -q && git remote add origin "$repo"
git fetch -q --depth 1 origin "$commit"
git checkout -q FETCH_HEAD
test "$(git rev-parse HEAD)" = "$commit"
echo "engine pinned at $commit"
