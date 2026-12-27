#!/usr/bin/env python3
"""Makes Bedbug's own caustics texture: light refracted by moving waves onto a floor below them.

Bedrock draws its water's caustics from a texture of its own, which is not shipped here. This builds
one from the physics instead. A wave height field that tiles a unit square and loops over the frames
bends parallel sunlight coming straight down; each ray is followed to a floor below and counted where
it lands, so the light gathers into bright, branching lines over dim gaps. The light is gathered eight
times finer than a texel, blurred by a fraction of a texel, and each texel takes the value at its own
middle: a line thinner than a texel is caught where it crosses a texel's middle and missed where it
passes beside it, so it reads as a chain of dots and short dashes along its own way.

Two things a single sheet of rays does not give are laid over the gathered light. The light reaching
the floor is not even: a broad, slow swell of brightness over a quarter to a half of the tile drifts
round the loop, and the whole frame brightens and dims a little from frame to frame, so lines and
floor rise and fall together. And light scattered in the water lifts the middle of each cell, while
the band right beside a line, which the line drew its light from, stays dark. The brightest values
then go to the pieces where lines meet rather than to a short dash on its own. The values are then
mapped onto the spread of Bedrock's own texture and written as a vertical strip of square frames, the
layout a pack's own caustics texture has.

What the texture is fitted to is Bedrock's own, measured in `scratchpad/bedrock-re/FINDINGS-RE.md`
of the main checkout, sections 19.4, 82.2, 82.5 and 94: its spread, its cells of about 9.5 texels
with no one wavelength, its one texel lines broken into dots that still line up along each line, the
runs of those dots, where the darkest texels lie in a cell, the slow envelope, no favoured axis, and
frames half a loop apart that do not correlate. `measure.py` beside this script takes the same
measures.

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
FINE = 8
BLUR = 1.0
# Water's index of refraction.
WATER = 1.33
# The swell of light over the tile as (kx, ky, turns over the loop): the eight longest waves the tile
# holds, all at one amplitude, mostly one turn over the loop so the swell is gone half a loop on, with
# two of them at two turns so it does not come back turned over either.
SWELL = [(1, 0, 1), (0, 1, 1), (1, 1, 2), (1, -1, -2), (2, 0, 1), (0, 2, 1), (2, 1, 1), (1, 2, 1)]
# How many frames the whole frame's brightness holds before it wanders on.
FLICKER_FRAMES = 1.5
# The share of the scattered light at each Chebyshev distance from a line (0, 1, 2, ... 6 and over):
# none at the line and in the two texels beside it, the whole of it in the middle of a cell.
SCATTERED = [0.0, 0.0, 0.0, 0.5, 0.8, 1.0, 1.0]
# The scattered light lies in soft patches: a noise blurred by this many texels, with the part under
# this many of its standard deviations below its mean left dark.
SCATTER_BLUR = 1.5
SCATTER_GATE = -0.81
# The weight a bright texel's light takes, by the size of its 8-connected piece of bright texels, when
# the values of the bright tail are handed out again: a short dash on its own gives way to the long
# pieces where lines meet. Any other size weighs one.
DASH_WEIGHT = {2: 0.8, 3: 0.9}
# The share of texels that are bright, the top tenth.
BRIGHT = 0.9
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
    turned over half a loop on, and of two alone the same field again. Each wave has a twin a quarter
    turn from it, at its own phase and pace, so the rows and the columns of the texture hold the same
    light."""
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
    twins = [(-ky, kx, amplitude, int(random.choice([-2, -1, -1, 1, 1, 2])), float(random.uniform(0, 2 * math.pi)))
             for kx, ky, amplitude, _, _ in chosen.values()]
    return list(chosen.values()) + twins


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


def swell(seed: int, strength: float, flicker: float) -> np.ndarray:
    """The share of the light that reaches each texel of each frame: `SWELL`'s waves summed to a
    standard deviation of one, and a random walk of the frame's brightness that loops, both raised as
    exponents so the light is scaled and never goes below nothing."""
    random = np.random.default_rng(seed)
    across = (np.arange(SIZE) + 0.5) / SIZE
    x, y = np.meshgrid(across, across)
    time = 2 * math.pi * np.arange(FRAMES)[:, None, None] / FRAMES
    field = sum(np.cos(2 * math.pi * (kx * x + ky * y) + turns * time + random.uniform(0, 2 * math.pi))
                for kx, ky, turns in SWELL)
    steps = random.standard_normal(FRAMES)
    offsets = np.minimum(np.arange(FRAMES), FRAMES - np.arange(FRAMES))
    kernel = np.exp(-offsets ** 2 / (2 * FLICKER_FRAMES ** 2))
    walk = np.real(np.fft.ifft(np.fft.fft(steps) * np.fft.fft(kernel)))
    return np.exp(strength * field / field.std() + flicker * ((walk - walk.mean()) / walk.std())[:, None, None])


def line_distance(lines: np.ndarray) -> np.ndarray:
    """The Chebyshev distance of each texel from the nearest line texel, held at the last of
    `SCATTERED`."""
    far = len(SCATTERED) - 1
    distance = np.full(lines.shape, far)
    grown = lines
    for step in range(far):
        distance[grown & (distance == far)] = step
        grown = np.max([np.roll(np.roll(grown, dy, 0), dx, 1) for dy in (-1, 0, 1) for dx in (-1, 0, 1)], axis=0)
    return distance


def scattered(frames: np.ndarray, seed: int, strength: float) -> np.ndarray:
    """The light with the scattered light added, `strength` times each frame's mean at its most:
    `SCATTERED` by the distance from the frame's top 12 % of texels, its lines, in soft patches."""
    random = np.random.default_rng(seed)
    share = np.array(SCATTERED)
    lifted = []
    for frame in frames:
        noise = blurred(random.standard_normal(frame.shape), SCATTER_BLUR)
        patches = np.maximum(noise / noise.std() - SCATTER_GATE, 0)
        distance = line_distance(frame > np.quantile(frame, 0.88))
        lifted.append(frame + strength * frame.mean() * share[distance] * patches / patches.mean())
    return np.stack(lifted)


def piece_sizes(mask: np.ndarray) -> np.ndarray:
    """The size of the 8-connected piece of a frame's mask each texel lies in, wrapping round the
    frame's edges, and nothing outside the mask."""
    size = mask.shape[0]
    sizes = np.zeros(mask.shape, int)
    for start in zip(*np.nonzero(mask)):
        if sizes[start]:
            continue
        piece, open_ = {start}, [start]
        while open_:
            y, x = open_.pop()
            for near in (((y + dy) % size, (x + dx) % size) for dy in (-1, 0, 1) for dx in (-1, 0, 1)):
                if mask[near] and near not in piece:
                    piece.add(near)
                    open_.append(near)
        for texel in piece:
            sizes[texel] = len(piece)
    return sizes


def dashes_weighed(gathered: np.ndarray) -> np.ndarray:
    """The light with the bright tail's values handed out again by each texel's light times
    `DASH_WEIGHT` of its piece, so the bright texels and the spread stay as they were and only which
    of them holds the brightest values changes."""
    bright = gathered > np.quantile(gathered, BRIGHT)
    sizes = np.stack([piece_sizes(frame) for frame in bright])[bright]
    weight = np.array([DASH_WEIGHT.get(int(piece), 1.0) for piece in sizes])
    order = np.argsort(np.argsort(gathered[bright] * weight))
    weighed = gathered.copy()
    weighed[bright] = np.sort(gathered[bright])[order]
    return weighed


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
    parser.add_argument("--depth", type=float, default=0.0293, help="the floor's depth in tiles")
    parser.add_argument("--rays", type=float, default=120.0, help="rays a texel")
    parser.add_argument("--waves", type=int, default=10, help="waves, each with a twin a quarter turn from it")
    parser.add_argument("--lowest", type=float, default=3.0, help="the fewest crests a wave puts across a tile")
    parser.add_argument("--highest", type=float, default=8.4, help="the most crests a wave puts across a tile")
    parser.add_argument("--slope", type=float, default=1.65)
    parser.add_argument("--seed", type=int, default=16)
    parser.add_argument("--swell", type=float, default=0.14, help="the swell's strength, as an exponent")
    parser.add_argument("--flicker", type=float, default=0.035, help="the frame brightness's, as an exponent")
    parser.add_argument("--scatter", type=float, default=0.33, help="the scattered light, in frame means")
    arguments = parser.parse_args()

    field = waves(arguments.seed, arguments.waves, arguments.lowest, arguments.highest, arguments.slope)
    starts = np.random.default_rng(arguments.seed + 1).random((2, int(SIZE * SIZE * arguments.rays)))
    gathered = np.stack([light(frame, field, arguments.depth, starts) for frame in range(FRAMES)])
    gathered *= swell(arguments.seed + 2, arguments.swell, arguments.flicker)
    gathered = dashes_weighed(scattered(gathered, arguments.seed + 3, arguments.scatter))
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
