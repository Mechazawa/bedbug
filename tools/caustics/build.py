#!/usr/bin/env python3
"""Makes Bedbug's own caustics texture: light refracted by moving waves onto a floor below them.

Bedrock draws its water's caustics from a texture of its own, which is not shipped here. This builds
one from the physics instead. A wave height field that tiles a unit square and loops over the frames
bends parallel sunlight coming straight down; each ray is followed to a floor below and counted where
it lands, so the light gathers into bright, branching lines over dim gaps. The light is gathered four
times finer than a texel, blurred by a fraction of a texel, and each texel takes the value at its own
middle: a line thinner than a texel is caught where it crosses a texel's middle and missed where it
passes beside it, so it reads as a chain of dots and short dashes along its own way. The values are
mapped onto the spread of Bedrock's own texture and written as a vertical strip of square frames, the
layout a pack's own caustics texture has.

What the texture is fitted to is Bedrock's own, measured in `scratchpad/bedrock-re/FINDINGS-RE.md`
of the main checkout, sections 19.4, 82.2 and 82.5: its spread, its cells of about 9.5 texels with no
one wavelength, its one texel lines broken into dots that still line up along each line, and frames
half a loop apart that do not correlate. `measure.py` beside this script takes the same measures.

    python3 tools/caustics/build.py            # writes the texture into the mod's resources
    python3 tools/caustics/build.py --out /tmp/caustics.png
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
SIZE = 32
# How much finer than a texel the light is gathered, and how far it is blurred there, in fine cells.
FINE = 4
BLUR = 0.7
# Water's index of refraction.
WATER = 1.33
# Bedrock's spread (FINDINGS-RE 19.4 and 82.2) as (share of texels at or under, value): exactly 0
# for 17.9 %, the first levels falling from there, then its quartiles and upper percentiles.
SPREAD = [(0.179, 0.0), (0.243, 1 / 255), (0.293, 2 / 255), (0.338, 3 / 255), (0.377, 4 / 255),
          (0.5, 0.0314), (0.75, 0.086), (0.9, 0.184), (0.95, 0.286), (0.99, 0.522), (1.0, 0.976)]


def waves(seed: int, count: int, lowest: float, highest: float,
          slope: float) -> list[tuple[int, int, float, int, float]]:
    """Each wave as (kx, ky, amplitude, turns over the loop, phase). Whole numbers of periods across the
    tile, so it tiles, from `lowest` to `highest` and at random headings, so no one wavelength or way
    stands out; an amplitude falling as the wavelength's power `slope`; and a whole number of turns over
    the loop, so it loops. One turn and two are mixed: waves of one turn alone would be the same field
    turned over half a loop on, and of two alone the same field again."""
    random = np.random.default_rng(seed)
    chosen: dict[tuple[int, int], tuple[int, int, float, int, float]] = {}
    while len(chosen) < count:
        length = random.uniform(lowest, highest)
        heading = random.uniform(0, math.pi)
        kx, ky = round(length * math.cos(heading)), round(length * math.sin(heading))
        if (kx, ky) == (0, 0) or (kx, ky) in chosen or (-kx, -ky) in chosen:
            continue
        amplitude = random.uniform(0.5, 1.0) / math.hypot(kx, ky) ** slope
        turns = int(random.choice([-2, -1, -1, 1, 1, 2]))
        chosen[(kx, ky)] = (kx, ky, amplitude, turns, float(random.uniform(0, 2 * math.pi)))
    return list(chosen.values())


def light(frame: int, field: list, depth: float, starts: np.ndarray) -> np.ndarray:
    """The light at the middle of each texel in one frame."""
    x, y = starts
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
    incoming = np.array([0.0, 0.0, -1.0])[:, None]
    ratio = 1 / WATER
    cosine = -(normal * incoming).sum(axis=0)
    refracted = ratio * incoming + (ratio * cosine - np.sqrt(1 - ratio * ratio * (1 - cosine * cosine))) * normal
    fine = SIZE * FINE
    land_x = np.floor((x + depth * refracted[0] / -refracted[2]) % 1 * fine).astype(int) % fine
    land_y = np.floor((y + depth * refracted[1] / -refracted[2]) % 1 * fine).astype(int) % fine
    gathered = np.bincount(land_y * fine + land_x, minlength=fine * fine).reshape(fine, fine).astype(float)
    return blurred(gathered, BLUR)[FINE // 2::FINE, FINE // 2::FINE]


def blurred(image: np.ndarray, sigma: float) -> np.ndarray:
    """A Gaussian blur that wraps round the tile's edges."""
    reach = max(1, int(math.ceil(3 * sigma)))
    offsets = np.arange(-reach, reach + 1)
    kernel = np.exp(-offsets ** 2 / (2 * sigma * sigma))
    kernel /= kernel.sum()
    across = sum(weight * np.roll(image, offset, axis=1) for offset, weight in zip(offsets, kernel))
    return sum(weight * np.roll(across, offset, axis=0) for offset, weight in zip(offsets, kernel))


def mapped(gathered: np.ndarray) -> np.ndarray:
    """Each texel as the value Bedrock's spread holds at the middle of the share of texels with as
    much light or less, so the histogram is Bedrock's."""
    levels, inverse, sizes = np.unique(gathered, return_inverse=True, return_counts=True)
    at = np.cumsum(sizes) / gathered.size
    middle = at - sizes / gathered.size / 2
    shares = np.concatenate([[0.0], [share for share, _ in SPREAD]])
    values = np.concatenate([[0.0], [value for _, value in SPREAD]])
    # Read between Bedrock's levels by the logarithm of the value, as its upper tail falls steeply.
    lit = values > 0
    table = np.where((levels == 0) | (middle < SPREAD[0][0]), 0.0,
                     np.exp(np.interp(middle, shares[lit], np.log(values[lit]))))
    return table[inverse].reshape(gathered.shape)


def main() -> int:
    parser = argparse.ArgumentParser(description=(__doc__ or "").split("\n\n")[0])
    parser.add_argument("--out", type=Path, default=TARGET)
    parser.add_argument("--depth", type=float, default=0.028, help="the floor's depth in tiles")
    parser.add_argument("--rays", type=float, default=80.0, help="rays a texel")
    parser.add_argument("--waves", type=int, default=24)
    parser.add_argument("--lowest", type=float, default=2.5, help="the fewest crests a wave puts across a tile")
    parser.add_argument("--highest", type=float, default=10.0, help="the most crests a wave puts across a tile")
    parser.add_argument("--slope", type=float, default=1.7)
    parser.add_argument("--seed", type=int, default=3)
    arguments = parser.parse_args()

    field = waves(arguments.seed, arguments.waves, arguments.lowest, arguments.highest, arguments.slope)
    starts = np.random.default_rng(arguments.seed + 1).random((2, int(SIZE * SIZE * arguments.rays)))
    gathered = np.stack([light(frame, field, arguments.depth, starts) for frame in range(FRAMES)])
    texels = np.round(mapped(gathered) * 255) / 255
    print(f"caustics: zero {(texels == 0).mean():.3f}, mean {texels.mean():.4f}, median {np.median(texels):.4f}, "
          f"q99 {np.quantile(texels, 0.99):.3f}, max {texels.max():.3f}")
    strip = (texels.reshape(FRAMES * SIZE, SIZE) * 255).astype(np.uint8)
    arguments.out.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(strip, "L").convert("RGBA").save(arguments.out, optimize=True)
    print(f"caustics: {FRAMES} frames of {SIZE} written to {arguments.out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
