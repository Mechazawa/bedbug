#!/usr/bin/env python3
"""The add-ons a pair of `pairs.py` carries, and their archives.

Every other pair shows a game with no add-on. A pair naming an add-on shows a path only an add-on
reaches, such as a biome's own fog, and is shot with that add-on installed in both editions:
`bedrock_pair.py prepare` copies its packs into the Bedrock pairs world, and `bedrock_pair.py java`
installs its archive in the Java half.

An add-on is a folder beside this script holding one folder per pack, each with its
`manifest.json`. Everything in it is written in this repository.

- `fogpair/` gives the vanilla desert a fog of its own (`fogpair:dust`) through a client biome file:
  air distances from 8 to 96 blocks, which apply in clear weather, and a volumetric air block. It
  names the desert's own atmospherics, lighting, grading and water, so only the fog differs from
  Bedrock's desert.

    python3 tools/capture/pair_addons.py fogpair     # build/pair-addons/fogpair/fogpair.mcaddon
"""

from __future__ import annotations

import argparse
import json
import sys
import zipfile
from dataclasses import dataclass
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]

# The fixed time every archive entry carries, so equal packs give equal bytes.
ZIP_TIME = (2020, 1, 1, 0, 0, 0)


@dataclass(frozen=True)
class Pack:
    folder: Path
    manifest: dict

    @property
    def uuid(self) -> str:
        return self.manifest["header"]["uuid"]

    @property
    def version(self) -> list[int]:
        return self.manifest["header"]["version"]

    @property
    def is_resources(self) -> bool:
        return any(module.get("type") == "resources" for module in self.manifest.get("modules", []))


@dataclass(frozen=True)
class PairAddon:
    name: str

    @property
    def folder(self) -> Path:
        return HERE / self.name

    def packs(self) -> list[Pack]:
        found = [Pack(manifest.parent, json.loads(manifest.read_text()))
                 for manifest in sorted(self.folder.glob("*/manifest.json"))]
        if not found:
            sys.exit(f"pair_addons: no pack under {self.folder}")
        return found

    def archive(self, directory: Path) -> Path:
        """Writes `<name>.mcaddon` into the directory, alone, and answers its path."""
        directory.mkdir(parents=True, exist_ok=True)
        for old in directory.glob("*.mcaddon"):
            old.unlink()
        written = directory / f"{self.name}.mcaddon"
        with zipfile.ZipFile(written, "w", zipfile.ZIP_DEFLATED) as archive:
            for pack in self.packs():
                for file in sorted(path for path in pack.folder.rglob("*") if path.is_file()):
                    entry = zipfile.ZipInfo(f"{pack.folder.name}/{file.relative_to(pack.folder).as_posix()}", ZIP_TIME)
                    entry.external_attr = 0o644 << 16
                    archive.writestr(entry, file.read_bytes(), zipfile.ZIP_DEFLATED)
        return written


def main() -> int:
    parser = argparse.ArgumentParser(description=(__doc__ or "").split("\n\n")[0])
    parser.add_argument("name", help="the add-on's folder beside this script, such as fogpair")
    parser.add_argument("--out", type=Path, help="the folder to write into (default build/pair-addons/<name>)")
    arguments = parser.parse_args()
    written = PairAddon(arguments.name).archive(arguments.out or ROOT / "build" / "pair-addons" / arguments.name)
    print(f"{written} ({written.stat().st_size} bytes)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
