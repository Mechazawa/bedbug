#!/usr/bin/env python3
"""Makes Bedbug's own caustics texture: light refracted by moving waves onto a floor below them.

Bedrock draws its water's caustics from a texture of its own, which is not shipped here. This builds
one from the physics instead. A wave height field that tiles a unit square and loops over the frames
bends parallel sunlight coming straight down; each ray is followed to a floor a fixed depth below
and counted where it lands, so the light gathers into the bright, branching lines over dim gaps that
caustics are. The counts are blurred a little, turned into the factor the shader reads, and written
as a vertical strip of square frames, the layout a pack's own caustics texture has.

The mapping from the light gathered to the texel is fitted to the spread of Bedrock's own texture,
read from its renderer (`scratchpad/bedrock-re/FINDINGS-RE.md` of the main checkout, section 19.4):
a mean of 0.0706, a median of 0.031, 8.8 % of texels over 0.2 and 2.4 % over 0.4. The script prints
the spread it reached.

    python3 tools/caustics/build.py            # writes the texture into the mod's resources
    python3 tools/caustics/build.py --out /tmp/caustics.png --size 64
"""

from __future__ import annotations

import argparse
import math
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
TARGET = ROOT / "src/main/resources/assets/mcaddon/textures/misc/caustics.png"

FRAMES = 64
# Water's index of refraction.
WATER = 1.33
# The spread Bedrock's own texture has (FINDINGS-RE 19.4).
WANTED_MEAN = 0.0706
WANTED_MEDIAN = 0.031
# The brightest a line gets, about where Bedrock's texture keeps its 99th percentile and above.
TOP = 0.7
# How much finer than a texel the light is gathered.
SUPERSAMPLE = 4
# How many crests of each wave cross a tile, two blocks of the floor at Bedrock's default scale, and
# how far the gathered light is blurred, in gathering cells. Together they set the size and the shape
# of the cells, fitted to the floor of Bedrock's picture of scene 06n seen from above: at 16 texels a
# block, the texels over its 70th percentile start 2.0 bright runs a block along each axis in 6.5
# pieces a square block, and those over its 85th 1.3 runs in 9.4 pieces of 4 texels each.
CRESTS = (4.75, 8.0)
BLUR = 1.6


def waves(seed: int) -> list[tuple[int, int, float, int, float]]:
    """Each wave as (kx, ky, amplitude, turns over the loop, phase): whole numbers of periods across
    the tile so it tiles, and whole turns over the frames so it loops. Their headings are spread
    evenly round the half circle, so no direction runs in streaks, and `CRESTS` cross a tile."""
    random = np.random.default_rng(seed)
    chosen: list[tuple[int, int, float, int, float]] = []
    count = 16
    for index in range(count):
        heading = math.pi * (index + random.uniform(0.2, 0.8)) / count
        for _ in range(100):
            length = random.uniform(*CRESTS)
            kx, ky = round(length * math.cos(heading)), round(length * math.sin(heading))
            if (kx, ky) not in [(c[0], c[1]) for c in chosen] and (-kx, -ky) not in [(c[0], c[1]) for c in chosen]:
                break
        turns = int(random.choice([-2, -1, 1, 2]))
        chosen.append((kx, ky, 1 / math.hypot(kx, ky) ** 1.6, turns, float(random.uniform(0, 2 * math.pi))))
    return chosen


def light(size: int, frame: int, field: list, depth: float, rays: int) -> np.ndarray:
    """The light gathered on the floor in one frame, `rays` rays a side, at `size` texels a side. It
    is gathered at four times that, blurred by `BLUR` gathering cells and averaged down, so a line is
    about a texel wide and runs on without breaking into the blobs a coarse gather leaves."""
    fine = size * SUPERSAMPLE
    coordinates = (np.arange(rays) + 0.5) / rays
    x, y = np.meshgrid(coordinates, coordinates)
    slope_x = np.zeros_like(x)
    slope_y = np.zeros_like(x)
    time = 2 * math.pi * frame / FRAMES
    for kx, ky, amplitude, turns, phase in field:
        angle = 2 * math.pi * (kx * x + ky * y) + turns * time + phase
        slope = -amplitude * 2 * math.pi * np.sin(angle)
        slope_x += slope * kx
        slope_y += slope * ky
    # The surface normal, and the downward ray refracted through it (Snell's law, vector form).
    normal = np.stack([-slope_x, -slope_y, np.ones_like(x)])
    normal /= np.linalg.norm(normal, axis=0)
    incoming = np.array([0.0, 0.0, -1.0])[:, None, None]
    ratio = 1 / WATER
    cosine = -(normal * incoming).sum(axis=0)
    sine_squared = ratio * ratio * (1 - cosine * cosine)
    refracted = ratio * incoming + (ratio * cosine - np.sqrt(1 - sine_squared)) * normal
    land_x = (x + depth * refracted[0] / -refracted[2]) % 1
    land_y = (y + depth * refracted[1] / -refracted[2]) % 1
    cells = (np.floor(land_y * fine).astype(int) % fine) * fine + np.floor(land_x * fine).astype(int) % fine
    counts = np.bincount(cells.ravel(), minlength=fine * fine).reshape(fine, fine).astype(float)
    gathered = blurred(counts / counts.mean(), BLUR)
    return gathered.reshape(size, SUPERSAMPLE, size, SUPERSAMPLE).mean(axis=(1, 3))


def blurred(image: np.ndarray, sigma: float) -> np.ndarray:
    """A Gaussian blur that wraps round the tile's edges."""
    reach = max(1, int(math.ceil(3 * sigma)))
    offsets = np.arange(-reach, reach + 1)
    kernel = np.exp(-offsets ** 2 / (2 * sigma * sigma))
    kernel /= kernel.sum()
    across = sum(weight * np.roll(image, offset, axis=1) for offset, weight in zip(offsets, kernel))
    return sum(weight * np.roll(across, offset, axis=0) for offset, weight in zip(offsets, kernel))


def mapped(gathered: np.ndarray, power: float) -> np.ndarray:
    """The texel for the light gathered: a curve rising as its power and saturating toward `TOP`, so a
    line is about as bright along its length as where lines cross, scaled so the median is Bedrock's."""
    scale = np.median(gathered) / (-math.log(1 - WANTED_MEDIAN / TOP)) ** (1 / power)
    return TOP * (1 - np.exp(-(gathered / scale) ** power))


def spread(values: np.ndarray) -> str:
    return (f"mean {values.mean():.4f}, median {np.median(values):.4f}, over 0.2 {(values > 0.2).mean():.3f}, "
            f"over 0.4 {(values > 0.4).mean():.3f}, 99th {np.percentile(values, 99):.3f}, max {values.max():.3f}")


def main() -> int:
    parser = argparse.ArgumentParser(description=(__doc__ or "").split("\n\n")[0])
    parser.add_argument("--out", type=Path, default=TARGET)
    parser.add_argument("--size", type=int, default=32, help="texels a side of each frame")
    parser.add_argument("--depth", type=float, default=0.045, help="the floor's depth in tiles")
    parser.add_argument("--seed", type=int, default=1)
    arguments = parser.parse_args()

    field = waves(arguments.seed)
    gathered = np.stack([light(arguments.size, frame, field, arguments.depth, arguments.size * 24)
                         for frame in range(FRAMES)])
    # The power that brings the mean to Bedrock's once the median is.
    low, high = 0.3, 8.0
    for _ in range(40):
        middle = (low + high) / 2
        if mapped(gathered, middle).mean() < WANTED_MEAN:
            low = middle
        else:
            high = middle
    values = mapped(gathered, (low + high) / 2)
    texels = np.round(values * 255) / 255
    print(f"caustics: power {(low + high) / 2:.3f}; {spread(texels)}")
    strip = (texels.reshape(FRAMES * arguments.size, arguments.size) * 255).astype(np.uint8)
    arguments.out.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(strip, "L").convert("RGBA").save(arguments.out, optimize=True)
    print(f"caustics: {FRAMES} frames of {arguments.size} written to {arguments.out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
