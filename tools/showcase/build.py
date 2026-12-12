#!/usr/bin/env python3
"""Builds the showcase add-on, the content the mod's gallery pictures are taken of.

Everything it ships is written in this repository: the JSON, the `.lang` file and the script live
under `pack/`, every texture is painted by `icons.py` and `skins.py`, and the pack icon is drawn by
`pack_icon.py`. It holds two mobs with their own geometry, animations and render controllers, two
blocks, four items, two particles, a biome with its own fog and colour grade, a camera preset, a
script opening a form, an NPC dialogue scene, and settings in both manifests.

    python3 tools/showcase/build.py                  # build/showcase/bedbug-showcase.mcaddon
    python3 tools/showcase/build.py --version 26.2   # and into that version's addons/
"""

from __future__ import annotations

import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "testpack"))

from build import ROOT, main, pack_files, png  # noqa: E402
from icons import ICONS  # noqa: E402
from pack_icon import SHOWCASE  # noqa: E402
from pack_icons import ICON_SIZE, enlarged  # noqa: E402
from skins import SKINS  # noqa: E402

PACK_DIRECTORIES = (("behaviour", "Bedbug Showcase BP"), ("resources", "Bedbug Showcase RP"))


def addon_contents() -> dict[str, bytes]:
    packed = {f"{inside}/{name}": body
              for source, inside in PACK_DIRECTORIES
              for name, body in pack_files(HERE / "pack" / source).items()}
    painted = {f"{PACK_DIRECTORIES[1][1]}/{name}": png(size, size, paint)
               for name, size, paint in ICONS + SKINS}
    icon = png(ICON_SIZE, ICON_SIZE, enlarged(SHOWCASE))
    icons = {f"{inside}/pack_icon.png": icon for _, inside in PACK_DIRECTORIES}
    return packed | painted | icons


if __name__ == "__main__":
    sys.exit(main((__doc__ or "").splitlines()[0],
                  ROOT / "build" / "showcase" / "bedbug-showcase.mcaddon",
                  addon_contents()))
