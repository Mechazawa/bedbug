#!/usr/bin/env bash
# Runs Gradle tasks with another Minecraft version active, then puts the committed 26.2 form back.
# Refuses while src/ holds uncommitted changes, because switching back restores src/ from git.
#
#   tools/on-version.sh 26.4 :26.4:checkstyleGametest :26.4:compileGametestJava
set -euo pipefail
cd "$(dirname "$0")/.."

if [ $# -lt 2 ]; then
    echo "usage: tools/on-version.sh <version> <gradle task>..." >&2
    exit 2
fi
version=$1
shift

if [ -n "$(git status --porcelain -- src/)" ]; then
    echo "on-version: src/ has uncommitted changes; commit them first, since switching back restores src/ from git" >&2
    exit 1
fi

restore() {
    ./gradlew -q "Reset active project" || true
    git checkout -q -- src/
}
trap restore EXIT

./gradlew -q "Set active project to $version"
./gradlew "$@"
