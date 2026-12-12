#!/usr/bin/env python3
"""Reads the scene light a capture wrote beside a picture with `--ungraded`, in Bedrock's lux, which is
what FINDINGS-style frame captures of Bedrock call scene units (pre-exposed value over the
pre-exposure).

    python3 tools/capture/ungraded.py <picture>.png.ungraded              # region means
    python3 tools/capture/ungraded.py <file> --at 0.5,0.01 --at 0.5,0.9    # pixels, as shares of the frame

A pixel is named by its place across and down from the top left, as shares of the width and height.
The regions are those of the pair tool's means.md: the top 30, middle 30 to 65 and low 65 to 100
percent of rows.
"""
import argparse
import struct
import sys
from pathlib import Path

REGIONS = (("all", 0.0, 1.0), ("top", 0.0, 0.3), ("mid", 0.3, 0.65), ("low", 0.65, 1.0))


def read(path: Path) -> tuple[int, int, list[float]]:
    data = path.read_bytes()
    width, height = struct.unpack_from("<ii", data)
    return width, height, list(struct.unpack_from(f"<{width * height * 3}f", data, 8))


def pixel(width: int, height: int, light: list[float], across: float, down: float) -> tuple[float, ...]:
    """The pixel at these shares from the top left; the file holds the bottom row first."""
    x = min(int(across * width), width - 1)
    y = height - 1 - min(int(down * height), height - 1)
    index = (y * width + x) * 3
    return tuple(light[index:index + 3])


def region(width: int, height: int, light: list[float], top: float, bottom: float) -> tuple[float, ...]:
    rows = range(height - 1 - min(int(bottom * height), height - 1) + 1, height - int(top * height))
    sums = [0.0, 0.0, 0.0]
    for row in rows:
        start = row * width * 3
        for channel in range(3):
            sums[channel] += sum(light[start + channel:start + width * 3:3])
    count = max(len(rows) * width, 1)
    return tuple(total / count for total in sums)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("file", type=Path)
    parser.add_argument("--at", action="append", default=[], help="a pixel as across,down shares")
    arguments = parser.parse_args()
    width, height, light = read(arguments.file)
    print(f"{arguments.file.name}: {width} x {height}, scene light in lux")
    for name, top, bottom in REGIONS:
        print(f"  {name:4} " + " ".join(f"{value:8.3f}" for value in region(width, height, light, top, bottom)))
    for place in arguments.at:
        across, down = (float(share) for share in place.split(","))
        print(f"  at {across:.3f},{down:.3f} " + " ".join(f"{value:8.3f}"
                                                        for value in pixel(width, height, light, across, down)))


if __name__ == "__main__":
    sys.exit(main())
