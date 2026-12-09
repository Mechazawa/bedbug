#!/usr/bin/env bash
# Keeps what a build downloads between runs of the home cluster's runners, on the volume each runner
# mounts at /cache: the Gradle home (wrapper, dependencies, the JDKs Gradle fetches, Loom's
# Minecraft files), Loom's shared project caches and the material the censuses read.
#
#   gradle-cache.sh restore   copies the newest snapshot into this checkout and ~/.gradle
#   gradle-cache.sh save      writes a new snapshot when the build files changed or the newest one
#                             is a week old, and keeps the one before it for runs still copying it
#
# Task outputs are not kept here: the S3 build cache (/opt/ci/s3-build-cache.init.gradle.kts) holds
# them. Without /cache both commands do nothing.
set -euo pipefail

cache=${CI_CACHE_DIR:-/cache}/gradle
gradle_home=${GRADLE_USER_HOME:-$HOME/.gradle}
checkout=$(cd "$(dirname "$0")/../.." && pwd)
max_age_days=7

[ -d "${CI_CACHE_DIR:-/cache}" ] || { echo "gradle-cache: no cache volume, nothing to do"; exit 0; }
mkdir -p "$cache"

# Changes to these files change what a build downloads.
build_key() {
    cd "$checkout"
    cat gradle/wrapper/gradle-wrapper.properties gradle.properties settings.gradle.kts \
        stonecutter.gradle.kts build.*.gradle.kts gradle/mod.gradle.kts versions/*/gradle.properties \
        | sha256sum | cut -c1-16
}

restore() {
    local snapshot="$cache/current"
    [ -d "$snapshot" ] || { echo "gradle-cache: no snapshot yet, this run starts cold"; return 0; }
    local started=$SECONDS
    mkdir -p "$gradle_home" "$checkout/.gradle/loom-cache" "$checkout/scratchpad"
    cp -a "$snapshot/gradle-home/." "$gradle_home/"
    cp -a "$snapshot/loom-cache/." "$checkout/.gradle/loom-cache/"
    [ -d "$snapshot/scratchpad" ] && cp -a "$snapshot/scratchpad/." "$checkout/scratchpad/"
    echo "gradle-cache: restored $(readlink "$snapshot") in $((SECONDS - started)) s"
}

save() {
    local key
    key=$(build_key)
    exec 9>"$cache/save.lock"
    flock -n 9 || { echo "gradle-cache: another run is saving, skipping"; return 0; }
    local current
    current=$(readlink "$cache/current" 2>/dev/null || true)
    if [ -n "$current" ] && [ "${current%%-*}" = "$key" ] \
        && [ -z "$(find "$cache/$current" -maxdepth 0 -mtime +"$max_age_days")" ]; then
        echo "gradle-cache: snapshot $current is current, not saving"
        return 0
    fi
    local started=$SECONDS name
    name="$key-$(date -u +%Y%m%d%H%M%S)"
    mkdir -p "$cache/$name.partial/gradle-home" "$cache/$name.partial/loom-cache"
    # The local build cache and the daemons' logs and registry are this run's alone.
    rsync -a --exclude /caches/build-cache-1 --exclude /daemon --exclude /native \
        --exclude '*.lock' --exclude /caches/journal-1/file-access.bin \
        "$gradle_home/" "$cache/$name.partial/gradle-home/"
    # The same three Loom caches tools/seed-worktree.sh shares: they hold no absolute paths.
    for part in minecraftMaven remapped_mods natives; do
        [ -d "$checkout/.gradle/loom-cache/$part" ] \
            && cp -a "$checkout/.gradle/loom-cache/$part" "$cache/$name.partial/loom-cache/"
    done
    for part in bedrock mcapi; do
        [ -d "$checkout/scratchpad/$part" ] && mkdir -p "$cache/$name.partial/scratchpad" \
            && cp -a "$checkout/scratchpad/$part" "$cache/$name.partial/scratchpad/"
    done
    mv "$cache/$name.partial" "$cache/$name"
    ln -sfn "$name" "$cache/current.new"
    mv -T "$cache/current.new" "$cache/current"
    # Keep the snapshot before this one: a run that started a moment ago may still be copying it.
    find "$cache" -mindepth 1 -maxdepth 1 -type d ! -name "$name" ! -name "$current" -exec rm -rf {} +
    echo "gradle-cache: saved $name ($(du -sh "$cache/$name" | cut -f1)) in $((SECONDS - started)) s"
}

case "${1:-}" in
    restore) restore ;;
    save) save ;;
    *) echo "usage: $0 restore|save" >&2; exit 2 ;;
esac
