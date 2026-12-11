#!/usr/bin/env python3
"""Writes the list of Mojang's files a client downloads as Bedrock's default visuals.

Bedrock draws Vibrant Visuals from its own resource pack's `atmospherics/`, `lighting/`,
`color_grading/`, `water/` and `fogs/` files and the client biome files naming them. Mojang's files
may not be committed or shipped, so a client fetches them from the public `bedrock-samples`
repository on its first start (`resource.DefaultVisuals`). What is committed is this list: the
commit they are pinned to, then a line per file with its path, the SHA-256 of its bytes, which the
client checks every download against, and its size, which the client counts its progress in.

    python3 tools/mojang/default_visuals.py                 # from scratchpad/bedrock/bedrock-samples
    python3 tools/mojang/default_visuals.py --tag v1.26.70.3

The tag is the bedrock-samples release of the engine version the mod follows
(`PackManifest.KNOWN_ENGINE`). The checkout is fetched to that tag when it lacks it.
"""

import argparse
import hashlib
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SAMPLES = ROOT / "scratchpad/bedrock/bedrock-samples"
LIST = ROOT / "src/main/resources/mcaddon/default_visuals.tsv"
TAG = "v1.26.70.3"

FOLDERS = ["resource_pack/atmospherics", "resource_pack/lighting", "resource_pack/color_grading",
           "resource_pack/water", "resource_pack/fogs", "resource_pack/biomes"]


def git(*arguments, text=True):
    return subprocess.run(["git", "-C", str(SAMPLES), *arguments], check=True, capture_output=True,
                          text=text).stdout


def wanted(path):
    if not path.endswith(".json"):
        return False
    return not path.startswith("resource_pack/biomes/") or path.endswith(".client_biome.json")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--tag", default=TAG)
    tag = parser.parse_args().tag

    if not SAMPLES.is_dir():
        sys.exit(f"default_visuals: no checkout at {SAMPLES}; run tools/census/fetch.sh")
    try:
        commit = git("rev-parse", tag + "^{commit}").strip()
    except subprocess.CalledProcessError:
        git("fetch", "--depth", "1", "origin", f"refs/tags/{tag}:refs/tags/{tag}")
        commit = git("rev-parse", tag + "^{commit}").strip()

    paths = sorted(path for path in git("ls-tree", "-r", "--name-only", commit, "--", *FOLDERS).splitlines()
                   if wanted(path))
    lines = [f"commit\t{commit}"]
    for path in paths:
        blob = git("show", f"{commit}:{path}", text=False)
        lines.append(f"{path}\t{hashlib.sha256(blob).hexdigest()}\t{len(blob)}")
    LIST.write_text("\n".join(lines) + "\n")
    print(f"default_visuals: {len(paths)} files of {tag} ({commit[:8]}) listed in {LIST.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
