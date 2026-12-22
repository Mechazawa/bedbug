#!/usr/bin/env python3
"""Measures a caustics strip the way FINDINGS-RE sections 82 and 94 describe Bedrock's own texture.

Each measure follows the sections' definitions: "line" texels are the top 12 % of the values, the
"ridge" the top 20 % of the 3 by 3 box-blurred field, "bright" texels the top 10 %, a cell interior
3 texels or more from a line texel (Chebyshev), cells the 5 by 5 minima of a Gaussian blur of sigma 2,
the envelope a Gaussian blur of sigma 4. Every frame wraps at its edges.

    python3 tools/caustics/measure.py src/main/resources/assets/mcaddon/textures/misc/caustics.png
"""

from __future__ import annotations

import argparse
import math
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image

# Bedrock's numbers from FINDINGS-RE 82.2, 82.5 and 94, for the side by side column; its local sd over
# mean is the middle of 82.2's six brightness bins. The bright run along the ridge is the walk of 94.1;
# the 1.77 of 82.5 divides every bright ridge texel by the run starts, a different ratio.
BEDROCK = {
    "zero share": 0.179, "mean": 0.0706, "median": 0.0314, "q90": 0.184, "q99": 0.522, "max": 0.976,
    "local sd/mean": 1.12, "high-pass share": 0.65, "ridge CV": 0.91, "line ends": 0.49,
    "line pieces/frame": 43, "line piece median": 1.5, "cells/frame": 11.3, "spectrum k1-3": 0.083,
    "spectrum peak ring": 0.098, "corr lag 1": 0.91, "corr lag 4": 0.56, "corr lag 32": -0.02,
    "axial brightest neighbour": 0.60, "interior mean": 0.025, "interior zero": 0.28,
    "line run mean": 1.31, "line runs of 1": 0.801, "line runs of 2": 0.131,
    "corr along ridge": 0.26, "corr across ridge": -0.22,
    "ridge runs/frame": 37.4, "bright run along ridge": 1.575, "ridge runs of 1": 0.614,
    "ridge runs of 2": 0.251, "ridge runs of 3-4": 0.127, "ridge runs of 5+": 0.008,
    "interior zero at 1": 0.070, "interior zero at 2": 0.372, "interior zero at 3": 0.283,
    "interior zero at 4+": 0.142, "mean at 4+": 0.0382, "interior level 1": 0.108,
    "interior level 2": 0.077, "interior local sd/mean": 1.02, "zeros in patches of 10+": 0.21,
    "lone speckles": 0.0008,
    "spectrum k1-2": 0.041, "sigma-4 CV": 0.148, "16-block CV": 0.141, "frame mean sd/mean": 0.073,
    "envelope corr lag 8": 0.52, "envelope corr lag 32": -0.44, "floor vs line density": 0.15,
    "bright single pieces": 0.524, "piece max size 1": 68, "piece max size 2": 86, "piece max size 3": 108,
    "piece max size 4": 119, "piece max size 5": 123, "piece max size 6+": 148,
    "piece max q90 size 2-3": 153, "corr right": 0.266, "corr down": 0.289,
}


def frames_of(path: Path) -> np.ndarray:
    image = np.asarray(Image.open(path).convert("RGBA"))[..., 0].astype(float) / 255
    size = image.shape[1]
    return image.reshape(-1, size, size)


def box(frame: np.ndarray) -> np.ndarray:
    return sum(np.roll(np.roll(frame, dy, 0), dx, 1) for dy in (-1, 0, 1) for dx in (-1, 0, 1)) / 9


def gaussian(frame: np.ndarray, sigma: float) -> np.ndarray:
    reach = int(math.ceil(3 * sigma))
    offsets = np.arange(-reach, reach + 1)
    kernel = np.exp(-offsets ** 2 / (2 * sigma * sigma))
    kernel /= kernel.sum()
    across = sum(w * np.roll(frame, o, 1) for o, w in zip(offsets, kernel))
    return sum(w * np.roll(across, o, 0) for o, w in zip(offsets, kernel))


def neighbours(mask: np.ndarray) -> np.ndarray:
    return sum(np.roll(np.roll(mask.astype(int), dy, 0), dx, 1)
               for dy in (-1, 0, 1) for dx in (-1, 0, 1) if dy or dx)


def pieces(mask: np.ndarray, diagonal: bool = True, members: bool = False) -> list:
    """Sizes of the 8-connected (or 4-connected) pieces of a mask on a wrapping frame, or each piece's
    texels when `members` is asked for."""
    size = mask.shape[0]
    seen = np.zeros_like(mask)
    steps = [(dy, dx) for dy in (-1, 0, 1) for dx in (-1, 0, 1) if (dy or dx) and (diagonal or not dy or not dx)]
    sizes = []
    for y, x in zip(*np.nonzero(mask)):
        if seen[y, x]:
            continue
        seen[y, x] = True
        open_ = deque([(y, x)])
        texels = []
        while open_:
            cy, cx = open_.popleft()
            texels.append((cy, cx))
            for dy, dx in steps:
                ny, nx = (cy + dy) % size, (cx + dx) % size
                if mask[ny, nx] and not seen[ny, nx]:
                    seen[ny, nx] = True
                    open_.append((ny, nx))
        sizes.append(texels if members else len(texels))
    return sizes


def local_minima(field: np.ndarray, reach: int = 2) -> int:
    lowest = np.min([np.roll(np.roll(field, dy, 0), dx, 1)
                     for dy in range(-reach, reach + 1) for dx in range(-reach, reach + 1)], axis=0)
    return int((field <= lowest).sum())


def radial_spectrum(frames: np.ndarray) -> np.ndarray:
    size = frames.shape[1]
    k = np.fft.fftfreq(size) * size
    radius = np.rint(np.hypot(*np.meshgrid(k, k))).astype(int)
    power = np.zeros(size // 2 + 1)
    for frame in frames:
        f = np.abs(np.fft.fft2(frame - frame.mean())) ** 2
        power += np.bincount(radius.ravel(), f.ravel(), minlength=radius.max() + 1)[:size // 2 + 1]
    power[0] = 0
    return power / power.sum()


def correlation(frames: np.ndarray, lag: int) -> float:
    a = frames.reshape(len(frames), -1)
    b = np.roll(a, -lag, 0)
    a, b = a - a.mean(1, keepdims=True), b - b.mean(1, keepdims=True)
    return float(np.mean((a * b).sum(1) / np.sqrt((a * a).sum(1) * (b * b).sum(1))))


def measure(frames: np.ndarray) -> dict[str, float]:
    values = frames.ravel()
    line_cut = np.quantile(values, 0.88)
    lines = frames > line_cut
    out: dict[str, float] = {
        "zero share": float((values == 0).mean()), "mean": float(values.mean()),
        "median": float(np.median(values)), "q90": float(np.quantile(values, 0.9)),
        "q99": float(np.quantile(values, 0.99)), "max": float(values.max()),
    }
    boxed = np.stack([box(f) for f in frames])
    std = np.stack([np.sqrt(np.maximum(box(f * f) - box(f) ** 2, 0)) for f in frames])
    lit = boxed > 0.014
    out["local sd/mean"] = float(np.median(std[lit] / boxed[lit]))
    centred = frames - frames.mean(axis=(1, 2), keepdims=True)
    out["high-pass share"] = float(((frames - boxed) ** 2).sum() / (centred ** 2).sum())
    ridge = boxed > np.quantile(boxed, 0.8)
    out["ridge CV"] = float(frames[ridge].std() / frames[ridge].mean())
    line_neighbours = np.stack([neighbours(m) for m in lines])
    out["line ends"] = float((line_neighbours[lines] < 2).mean())
    sizes = [s for m in lines for s in pieces(m)]
    out["line pieces/frame"] = len(sizes) / len(frames)
    out["line piece median"] = float(np.median(sizes))
    out["cells/frame"] = float(np.mean([local_minima(gaussian(f, 2.0)) for f in frames]))
    spectrum = radial_spectrum(frames)
    out["spectrum k1-3"] = float(spectrum[1:4].sum())
    out["spectrum peak ring"] = float(spectrum.max())
    for lag in (1, 4, 32):
        out[f"corr lag {lag}"] = correlation(frames, lag)
    top = frames > np.quantile(values, 0.97)
    axial = []
    for frame, mask in zip(frames, top):
        around = {(dy, dx): np.roll(np.roll(frame, -dy, 0), -dx, 1)
                  for dy in (-1, 0, 1) for dx in (-1, 0, 1) if dy or dx}
        best = np.argmax(np.stack(list(around.values())), axis=0)
        keys = list(around)
        axial += [keys[b][0] == 0 or keys[b][1] == 0 for b in best[mask]]
    out["axial brightest neighbour"] = float(np.mean(axial))
    near = np.zeros_like(lines)
    for dy in range(-2, 3):
        for dx in range(-2, 3):
            near |= np.roll(np.roll(lines, dy, 1), dx, 2)
    interior = frames[~near]
    out["interior mean"] = float(interior.mean())
    out["interior zero"] = float((interior == 0).mean())
    lengths = np.array([length for m in lines for length in runs(m)])
    out["line run mean"] = float(lengths.mean())
    out["line runs of 1"] = float((lengths == 1).mean())
    out["line runs of 2"] = float((lengths == 2).mean())
    bright_cut = np.quantile(values, 0.9)
    along, across, bright_runs = ridge_shape(frames, ridge, bright_cut)
    out["corr along ridge"] = along
    out["corr across ridge"] = across
    out["ridge runs/frame"] = len(bright_runs) / len(frames)
    out["bright run along ridge"] = float(bright_runs.mean())
    out["ridge runs of 1"] = float((bright_runs == 1).mean())
    out["ridge runs of 2"] = float((bright_runs == 2).mean())
    out["ridge runs of 3-4"] = float(((bright_runs == 3) | (bright_runs == 4)).mean())
    out["ridge runs of 5+"] = float((bright_runs >= 5).mean())
    out |= floor_measures(frames, lines)
    out |= envelope_measures(frames, lines, spectrum)
    out |= piece_measures(frames, frames > bright_cut)
    out["corr right"] = float(np.corrcoef(frames.ravel(), np.roll(frames, -1, 2).ravel())[0, 1])
    out["corr down"] = float(np.corrcoef(frames.ravel(), np.roll(frames, -1, 1).ravel())[0, 1])
    return out


def line_distance(lines: np.ndarray, reach: int = 4) -> np.ndarray:
    """The Chebyshev distance of each texel from the nearest line texel, held at `reach`."""
    distance = np.full(lines.shape, reach)
    grown = lines.copy()
    for step in range(reach):
        distance[grown & (distance == reach)] = step
        grown = np.max([np.roll(np.roll(grown, dy, 1), dx, 2) for dy in (-1, 0, 1) for dx in (-1, 0, 1)], axis=0)
    return distance


def floor_measures(frames: np.ndarray, lines: np.ndarray) -> dict[str, float]:
    """FINDINGS-RE 94.2: where the darkest texels lie between the lines, and how clean the floor is."""
    levels = np.rint(frames * 255)
    distance = line_distance(lines)
    interior = distance >= 3
    out = {f"interior zero at {d}": float((levels[distance == d] == 0).mean()) for d in (1, 2, 3)}
    out["interior zero at 4+"] = float((levels[distance == 4] == 0).mean())
    out["mean at 4+"] = float(frames[distance == 4].mean())
    out["interior level 1"] = float((levels[interior] == 1).mean())
    out["interior level 2"] = float((levels[interior] == 2).mean())
    boxed = np.stack([box(f) for f in frames])
    std = np.stack([np.sqrt(np.maximum(box(f * f) - box(f) ** 2, 0)) for f in frames])
    lit = interior & (boxed > 0)
    out["interior local sd/mean"] = float(np.median(std[lit] / boxed[lit]))
    sizes = np.array([s for f in levels for s in pieces(f == 0, diagonal=False)])
    out["zeros in patches of 10+"] = float(sizes[sizes >= 10].sum() / sizes.sum())
    dim = np.stack([np.max([np.roll(np.roll(f, dy, 0), dx, 1) for dy, dx in ((0, 1), (0, -1), (1, 0), (-1, 0))],
                           axis=0) <= 1 for f in levels])
    out["lone speckles"] = float(((levels >= 3) & dim & interior).sum() / interior.sum())
    return out


def envelope_measures(frames: np.ndarray, lines: np.ndarray, spectrum: np.ndarray) -> dict[str, float]:
    """FINDINGS-RE 94.3: the brightness that changes over a quarter to a half of the tile."""
    envelope = np.stack([gaussian(f, 4.0) for f in frames])
    half = frames.shape[1] // 2
    blocks = frames.reshape(len(frames), 2, half, 2, half).mean(axis=(2, 4)).reshape(len(frames), -1)
    means = frames.mean(axis=(1, 2))
    density = np.stack([gaussian(m.astype(float), 4.0) for m in lines])
    open_floor = np.stack([gaussian(f * ~m, 4.0) for f, m in zip(frames, lines)])
    return {
        "spectrum k1-2": float(spectrum[1:3].sum()),
        "sigma-4 CV": float(np.mean(envelope.std(axis=(1, 2)) / envelope.mean(axis=(1, 2)))),
        "16-block CV": float(np.mean(blocks.std(axis=1) / blocks.mean(axis=1))),
        "frame mean sd/mean": float(means.std() / means.mean()),
        "envelope corr lag 8": correlation(envelope, 8),
        "envelope corr lag 32": correlation(envelope, 32),
        "floor vs line density": float(np.corrcoef(density.ravel(), open_floor.ravel())[0, 1]),
    }


def piece_measures(frames: np.ndarray, bright: np.ndarray) -> dict[str, float]:
    """FINDINGS-RE 94.4: the brightest level of each 8-connected piece of bright texels, by its size."""
    found = []
    for frame, mask in zip(frames, bright):
        for members in pieces(mask, members=True):
            found.append((len(members), 255 * max(frame[y, x] for y, x in members)))
    sizes = np.array([size for size, _ in found])
    peaks = np.array([peak for _, peak in found])
    out = {"bright single pieces": float((sizes == 1).mean())}
    for size in range(1, 6):
        out[f"piece max size {size}"] = float(np.median(peaks[sizes == size]))
    out["piece max size 6+"] = float(np.median(peaks[sizes >= 6]))
    out["piece max q90 size 2-3"] = float(np.quantile(peaks[(sizes == 2) | (sizes == 3)], 0.9))
    return out


def runs(mask: np.ndarray) -> list[int]:
    """Lengths of the runs of a mask along its rows and its columns, each wrapping round its frame."""
    lengths = []
    for line in list(mask) + list(mask.T):
        if line.all():
            lengths.append(len(line))
            continue
        start = int(np.argmin(line))
        count = 0
        for on in np.roll(line, -start):
            if on:
                count += 1
            elif count:
                lengths.append(count)
                count = 0
        if count:
            lengths.append(count)
    return lengths


STEPS = [(0, 1), (1, 1), (1, 0), (1, -1)]


def ridge_shape(frames: np.ndarray, ridge: np.ndarray, bright_cut: float) -> tuple[float, float, np.ndarray]:
    """On ridge texels, the correlation of a texel with its neighbour along the local line and across
    it, and the lengths of the runs over `bright_cut` stepped along the line from a ridge texel whose
    texel one step back is not bright (FINDINGS-RE 94.1). The line runs across
    the gradient (central differences blurred 3 by 3) of a structure tensor blurred 3 by 3, rounded to
    one of the 8 neighbours."""
    pairs_along, pairs_across, bright_runs = [], [], []
    for frame, on_ridge in zip(frames, ridge):
        gy = box(np.roll(frame, -1, 0) - np.roll(frame, 1, 0))
        gx = box(np.roll(frame, -1, 1) - np.roll(frame, 1, 1))
        jxx, jyy, jxy = box(gx * gx), box(gy * gy), box(gx * gy)
        # The direction of the gradient, then the line a quarter turn from it.
        angle = 0.5 * np.arctan2(2 * jxy, jxx - jyy) + np.pi / 2
        step = np.rint((angle % np.pi) / (np.pi / 4)).astype(int) % 4
        size = frame.shape[0]
        for y, x in zip(*np.nonzero(on_ridge)):
            dy, dx = STEPS[step[y, x]]
            cy, cx = STEPS[(step[y, x] + 2) % 4]
            pairs_along.append((frame[y, x], frame[(y + dy) % size, (x + dx) % size]))
            pairs_across.append((frame[y, x], frame[(y + cy) % size, (x + cx) % size]))
            if frame[y, x] > bright_cut and frame[(y - dy) % size, (x - dx) % size] <= bright_cut:
                length = 1
                while length < size and frame[(y + length * dy) % size, (x + length * dx) % size] > bright_cut:
                    length += 1
                bright_runs.append(length)
    along = np.array(pairs_along)
    across = np.array(pairs_across)
    return float(np.corrcoef(along.T)[0, 1]), float(np.corrcoef(across.T)[0, 1]), np.array(bright_runs)


def main() -> int:
    parser = argparse.ArgumentParser(description=(__doc__ or "").split("\n\n")[0])
    parser.add_argument("strips", type=Path, nargs="+")
    arguments = parser.parse_args()
    results = [measure(frames_of(path)) for path in arguments.strips]
    print("| measure | Bedrock | " + " | ".join(p.stem for p in arguments.strips) + " |")
    print("|---|---|" + "---|" * len(results))
    for key, bedrock in BEDROCK.items():
        print(f"| {key} | {bedrock:g} | " + " | ".join(f"{r[key]:.3g}" for r in results) + " |")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
