#!/usr/bin/env python3
"""Writes the fingerprints of Mojang's own pack entries that a pack may copy unchanged.

Many add-ons ship a copy of one of Mojang's files, such as the whole `sounds.json` or the diamond
helmet's attachable, and change one entry of it. The mod applies an entry naming one of the game's
own mobs, items, biomes or the player only where it differs from Mojang's, so it has to know what
Mojang's says. Mojang's files may not be committed, so this commits a hash of each entry instead,
for every version of the file in the history of `bedrock-samples` (from 1.19.30 in September 2022),
because a pack written years ago carries the file as it was then.

    python3 tools/mojang/fingerprints.py            # clones the history when it is absent
    python3 tools/mojang/fingerprints.py --hash <file.json>   # one value's fingerprint

The table is `src/main/resources/mcaddon/mojang_copies.tsv`: a line per kind and id, the
fingerprints of every version after it. `bedrock.MojangCopy` reads it and hashes a pack's entry the
same way, so the two halves of `canonical` below have to stay in step with `MojangCopy.canonical`.
"""

import argparse
import hashlib
import subprocess
import sys
from collections import defaultdict
from decimal import Decimal
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools/census"))
from components import lenient_text  # noqa: E402

HISTORY = ROOT / "scratchpad/bedrock/bedrock-samples-history"
TABLE = ROOT / "src/main/resources/mcaddon/mojang_copies.tsv"
REMOTE = "https://github.com/Mojang/bedrock-samples.git"

PATHS = ["resource_pack/sounds.json", "resource_pack/attachables", "resource_pack/fogs",
         "resource_pack/biomes_client.json", "resource_pack/biomes", "resource_pack/lighting",
         "resource_pack/atmospherics", "behavior_pack/entities/player.json"]

PLAYER_COMPONENTS = ["minecraft:player.hunger", "minecraft:player.saturation",
                     "minecraft:player.exhaustion", "minecraft:player.level",
                     "minecraft:player.experience", "minecraft:exhaustion_values"]


def canonical(value):
    """The value as one string: keys sorted, numbers in their shortest plain decimal form."""
    if isinstance(value, dict):
        return "{" + ",".join(quoted(key) + ":" + canonical(value[key]) for key in sorted(value)) + "}"
    if isinstance(value, list):
        return "[" + ",".join(canonical(item) for item in value) + "]"
    if isinstance(value, str):
        return quoted(value)
    if isinstance(value, bool):
        return "true" if value else "false"
    if value is None:
        return "null"
    number = Decimal(value)
    return "0" if number == 0 else format(number.normalize(), "f")


def quoted(text):
    return '"' + text.replace("\\", "\\\\").replace('"', '\\"') + '"'


def fingerprint(value):
    return hashlib.sha256(canonical(value).encode("utf-8")).hexdigest()[:16]


def parse(body):
    return lenient_text(body, parse_float=Decimal, parse_int=Decimal)


def bare(identifier):
    return identifier[len("minecraft:"):] if identifier.startswith("minecraft:") else identifier


def described(root, section):
    """The body of a file holding one described settings object, and its identifier."""
    body = root.get(section) if isinstance(root, dict) else None
    description = body.get("description") if isinstance(body, dict) else None
    identifier = description.get("identifier") if isinstance(description, dict) else None
    return (identifier, body) if isinstance(identifier, str) else (None, None)


def entries(path, root):
    """Every (kind, id, value) one of Mojang's files carries."""
    if path == "resource_pack/sounds.json":
        mobs = root.get("entity_sounds", {}).get("entities", {})
        for name, entry in mobs.items():
            if isinstance(entry, dict):
                yield "entity_sounds", name, entry
    elif path == "behavior_pack/entities/player.json":
        components = root.get("minecraft:entity", {}).get("components", {})
        for component in PLAYER_COMPONENTS:
            for field, value in (components.get(component) or {}).items():
                yield "player", component + " " + field, value
    elif path == "resource_pack/biomes_client.json":
        for name, entry in (root.get("biomes") or {}).items():
            if isinstance(entry, dict) and isinstance(entry.get("fog_identifier"), str):
                yield "biome_fog", bare(name), entry["fog_identifier"]
    elif path.startswith("resource_pack/biomes/"):
        identifier, body = described(root, "minecraft:client_biome")
        fog = ((body or {}).get("components") or {}).get("minecraft:fog_appearance") or {}
        if identifier and isinstance(fog.get("fog_identifier"), str):
            yield "biome_fog", bare(identifier), fog["fog_identifier"]
    else:
        for kind, folder, section in (("attachable", "attachables", "minecraft:attachable"),
                                      ("fog", "fogs", "minecraft:fog_settings"),
                                      ("lighting", "lighting", "minecraft:lighting_settings"),
                                      ("atmospherics", "atmospherics", "minecraft:atmosphere_settings")):
            if path.startswith("resource_pack/" + folder + "/"):
                identifier, body = described(root, section)
                if identifier:
                    yield kind, identifier, body


def git(*arguments, stdin=None):
    return subprocess.run(["git", "-C", str(HISTORY), *arguments], check=True, capture_output=True,
                          input=stdin).stdout


def fetch_history():
    """A clone of every commit holding only the blobs of the files read here."""
    if not HISTORY.exists():
        HISTORY.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(["git", "clone", "--quiet", "--filter=blob:none", "--no-checkout", REMOTE,
                        str(HISTORY)], check=True)
    else:
        git("fetch", "--quiet", "origin")
    missing = git("rev-list", "--objects", "--all", "--missing=print", "--", *PATHS).decode().split()
    wanted = [line[1:] for line in missing if line.startswith("?")]
    if wanted:
        git("-c", "fetch.negotiationAlgorithm=noop", "fetch", "--quiet", "--no-tags",
            "--no-write-fetch-head", "--filter=blob:none", "origin", *wanted)


def blobs():
    """Each distinct (path, blob) the history holds under the paths read here."""
    seen = set()
    for commit in git("rev-list", "--all", "--", *PATHS).decode().split():
        listing = git("ls-tree", "-r", "-z", commit, "--", *PATHS).decode().split("\0")
        for line in filter(None, listing):
            meta, path = line.split("\t", 1)
            seen.add((path, meta.split()[2]))
    return sorted(seen)


def read_blobs(found):
    batch = git("cat-file", "--batch", stdin="".join(blob + "\n" for _, blob in found).encode())
    offset = 0
    for path, _ in found:
        header_end = batch.index(b"\n", offset)
        size = int(batch[offset:header_end].split()[2])
        yield path, batch[header_end + 1:header_end + 1 + size].decode("utf-8-sig")
        offset = header_end + 1 + size + 1


def build():
    fetch_history()
    table = defaultdict(set)
    unreadable = 0
    for path, body in read_blobs(blobs()):
        if not path.endswith(".json"):
            continue
        try:
            root = parse(body)
        except ValueError:
            unreadable += 1
            continue
        for kind, identifier, value in entries(path, root):
            table[(kind, identifier)].add(fingerprint(value))

    lines = [f"{kind}\t{identifier}\t{','.join(sorted(hashes))}"
             for (kind, identifier), hashes in sorted(table.items())]
    TABLE.parent.mkdir(parents=True, exist_ok=True)
    TABLE.write_text("\n".join(lines) + "\n", encoding="utf-8")
    kinds = defaultdict(int)
    for kind, _ in table:
        kinds[kind] += 1
    print(f"{TABLE.relative_to(ROOT)}: {len(lines)} entries, "
          f"{sum(len(hashes) for hashes in table.values())} fingerprints, {unreadable} files unreadable")
    for kind in sorted(kinds):
        print(f"  {kind}: {kinds[kind]}")


def main():
    global HISTORY
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--hash", type=Path, help="print the fingerprint of the JSON in this file")
    parser.add_argument("--history", type=Path, default=HISTORY,
                        help="the bedrock-samples clone to read, made when absent")
    options = parser.parse_args()
    HISTORY = options.history.resolve()
    if options.hash:
        print(fingerprint(parse(options.hash.read_text(encoding="utf-8"))))
    else:
        build()


if __name__ == "__main__":
    main()
