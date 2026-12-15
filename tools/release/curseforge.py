#!/usr/bin/env python3
"""Uploads built jars as CurseForge files. The token is read from CURSEFORGE_TOKEN.

The upload API cannot list a project's files, so running this again for a version uploads its jars
again."""
import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path

from jars import gradle_property, mod_jars, multipart, release_type, sort_key

API = "https://minecraft.curseforge.com/api"
PROJECT = 1876063
USER_AGENT = "Mechazawa/bedbug release"
RELATIONS = {
    "projects": [
        {"slug": "fabric-api", "type": "requiredDependency"},
        {"slug": "irisshaders", "type": "optionalDependency"},
    ]
}


def call(method, url, token, body=None, content_type=None):
    headers = {"User-Agent": USER_AGENT}
    if token:
        headers["X-Api-Token"] = token
    if content_type:
        headers["Content-Type"] = content_type
    request = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request) as response:
            raw = response.read()
    except urllib.error.HTTPError as error:
        sys.exit(f"{method} {url} failed: {error.code} {error.read().decode(errors='replace')}")
    return json.loads(raw) if raw else None


class GameVersions:
    """CurseForge's game version ids, which it groups by type: one type per Minecraft minor version,
    and one each for the mod loaders, the Java versions and the environments."""

    def __init__(self, types, versions):
        slugs = {kind["id"]: kind["slug"] for kind in types}
        self.versions = [(slugs.get(version["gameVersionTypeID"], ""), version) for version in versions]

    @classmethod
    def fetch(cls, token):
        return cls(call("GET", f"{API}/game/version-types", token), call("GET", f"{API}/game/versions", token))

    @classmethod
    def placeholder(cls, minecraft_versions, java_versions):
        """Made-up ids for a dry run, which sends no request."""
        names = [("minecraft-placeholder", name) for name in minecraft_versions]
        names += [("modloader", "Fabric"), ("environment", "Client"), ("environment", "Server")]
        names += [("java", f"Java {java}") for java in java_versions]
        slugs = sorted({slug for slug, _ in names})
        types = [{"id": index, "slug": slug} for index, slug in enumerate(slugs)]
        versions = [
            {"id": 1000 + index, "gameVersionTypeID": slugs.index(slug), "name": name}
            for index, (slug, name) in enumerate(names)
        ]
        return cls(types, versions)

    def find(self, type_prefix, name):
        return next(
            (version["id"] for slug, version in self.versions if slug.startswith(type_prefix) and version["name"] == name),
            None,
        )

    def names(self, ids):
        return [version["name"] for _, version in self.versions if version["id"] in ids]

    def of(self, minecraft):
        """The ids of the Minecraft version, Fabric, the Java version the jar needs and both
        environments. Exits when CurseForge lists no such Minecraft version yet."""
        minecraft_id = self.find("minecraft", minecraft)
        if minecraft_id is None:
            sys.exit(f"CurseForge lists no Minecraft version {minecraft} yet")
        java = gradle_property(minecraft, "deps.java")
        wanted = [("modloader", "Fabric"), ("java", f"Java {java}"), ("environment", "Client"), ("environment", "Server")]
        found = [self.find(prefix, name) for prefix, name in wanted]
        missing = [name for (_, name), found_id in zip(wanted, found) if found_id is None]
        if missing:
            print(f"{minecraft}: CurseForge lists no {', '.join(missing)}, left off the file")
        return [minecraft_id] + [found_id for found_id in found if found_id is not None]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True, help="mod version without the leading v")
    parser.add_argument("--changelog", help="changelog text; defaults to a link to the GitHub release")
    parser.add_argument("--dry-run", action="store_true", help="print what would be sent, send nothing")
    parser.add_argument("jars", nargs="+", type=Path)
    args = parser.parse_args()

    jars = mod_jars(args.jars)

    token = os.environ.get("CURSEFORGE_TOKEN")
    if not token and not args.dry_run:
        sys.exit("CURSEFORGE_TOKEN is not set")

    changelog = args.changelog or f"https://github.com/Mechazawa/bedbug/releases/tag/v{args.version}"
    if args.dry_run:
        game_versions = GameVersions.placeholder(jars, {gradle_property(minecraft, "deps.java") for minecraft in jars})
    else:
        game_versions = GameVersions.fetch(token)

    for minecraft in sorted(jars, key=sort_key):
        jar = jars[minecraft]
        name = f"Bedbug {args.version}+{minecraft}"
        metadata = {
            "changelog": changelog,
            "changelogType": "markdown",
            "displayName": name,
            "releaseType": release_type(args.version),
            "gameVersions": game_versions.of(minecraft),
            "relations": RELATIONS,
        }
        if args.dry_run:
            print(f"POST {API}/projects/{PROJECT}/upload-file file={jar} ({jar.name})")
            print(json.dumps(metadata, indent=2))
            print("gameVersions are " + ", ".join(game_versions.names(metadata["gameVersions"])))
            continue
        body, content_type = multipart("metadata", metadata, jar)
        created = call("POST", f"{API}/projects/{PROJECT}/upload-file", token, body, content_type)
        print(f"{name}: uploaded as file {created['id']}")


if __name__ == "__main__":
    main()
