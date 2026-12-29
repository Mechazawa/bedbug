#!/bin/bash
# Every check this repository has, in the order that fails fastest.
#
# The build covers four Minecraft versions, checkstyle, the unit tests and the in-game tests. The
# censuses say how much of the published Bedrock vocabulary the mod answers, which the in-game
# coverage report cannot: that one sees only what a loaded pack asked for. The harness drives real
# servers and clients, and the scenes open a world with a player in it.
#
#   tools/checkall.sh            # build, censuses and the harness
#   tools/checkall.sh --quick    # build and censuses only
#   tools/checkall.sh --scenes   # and the in-game scenes, which open a window
set -u

cd "$(dirname "$0")/.." || exit 2
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@25}

quick=0
scenes=0
for argument in "$@"; do
    case "$argument" in
        --quick) quick=1 ;;
        --scenes) scenes=1 ;;
        *) echo "unknown option: $argument" >&2; exit 2 ;;
    esac
done

failed=()
step() {
    local name="$1"; shift
    echo "=== $name"
    if "$@"; then
        echo "--- $name ok"
    else
        echo "--- $name FAILED"
        failed+=("$name")
    fi
}

# The censuses measure against material that is not committed, so it is fetched if absent.
bash tools/census/fetch.sh >/dev/null 2>&1

step "script modules link" python3 tools/modules/check.py
step "pair cloud clocks" python3 -m unittest tools/capture/test_pairs.py
step "lenient JSON reader" python3 -m unittest tools/census/test_mojang.py
started=$(mktemp)
step "build, four versions" ./gradlew build --console=plain -q
# A client game test run that stopped ticking is ended by its watchdog, whose dump starts with the
# line naming the test.
find versions/*/build/run/clientGameTest-* -maxdepth 1 -name 'hang-*.txt' -newer "$started" \
    -exec head -n 1 {} \; 2>/dev/null
rm -f "$started"
step "script surface census" python3 tools/census/script.py --strict
step "component census" python3 tools/census/components.py --strict
step "component field census" python3 tools/census/fields.py --strict
step "model census" python3 tools/census/model.py --strict
step "command census" python3 tools/census/commands.py --strict
step "particle census" python3 tools/census/particles.py --strict
step "data census" python3 tools/census/data.py --strict
step "declaration census" python3 tools/census/declaration.py --strict
step "pack file census" python3 tools/census/packfiles.py --strict
step "manifest census" python3 tools/census/manifest.py --strict
step "item and block id census" python3 tools/census/ids.py --strict

if [ "$quick" -eq 0 ]; then
    # The packs this repository owns, rebuilt so a stale archive cannot pass for a fresh one.
    for version in 1.20.1 1.21.1 26.1.2 26.2 26.3 26.4; do
        python3 tools/testpack/build.py --version "$version" >/dev/null
        python3 tools/testpack/build_modules.py --version "$version" >/dev/null
        python3 tools/testpack/build_gametests.py --version "$version" >/dev/null
        python3 tools/testpack/build_blockprobe.py --version "$version" >/dev/null
    done
    step "servers and clients" python3 tools/verify/verify.py all
    # 26.2 alone, because it is the one target that carries every companion mod: the two remapped
    # targets lose the ones that ship libraries inside themselves.
    step "beside other mods" python3 tools/verify/verify.py companions --version 26.2
fi

if [ "$scenes" -eq 1 ]; then
    step "scenes in a world" python3 tools/scene/scene.py --version 26.2
fi

echo
if [ ${#failed[@]} -eq 0 ]; then
    echo "PASS  everything"
    exit 0
fi
echo "FAIL  ${failed[*]}"
exit 1
