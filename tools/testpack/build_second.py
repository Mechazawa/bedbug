#!/usr/bin/env python3
"""Builds a second add-on to load beside the test pack, so a gap can be checked against its add-on.

It is a behaviour pack under the namespace `tq` holding one entity, `tq:hermit`, which declares the
component `tq:second_pack_component`, and a script that calls `MolangVariableMap.setVector3`. Neither
is something the test pack asks for, and this mod implements neither, so each is a gap of this
add-on alone.

Everything it ships is written in this repository, under `second/`, and its icon is drawn by
`pack_icons.py`.

    python3 tools/testpack/build_second.py                  # build/testpack/second-addon.mcaddon
    python3 tools/testpack/build_second.py --version 26.2   # and into that version's addons/
"""

import sys
from pathlib import Path

from build import ROOT, main, pack_files, png
from pack_icons import ICON_SIZE, SECOND, enlarged

SOURCE = Path(__file__).resolve().parent / "second"

# The name the pack takes inside the archive, spelled the way a Bedrock author names one.
INSIDE = "Second Test Add-On BP"


if __name__ == "__main__":
    sys.exit(main((__doc__ or "").splitlines()[0],
                  ROOT / "build" / "testpack" / "second-addon.mcaddon",
                  {f"{INSIDE}/{name}": body for name, body in pack_files(SOURCE).items()}
                  | {f"{INSIDE}/pack_icon.png": png(ICON_SIZE, ICON_SIZE, enlarged(SECOND))}))
