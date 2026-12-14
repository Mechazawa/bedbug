#!/usr/bin/env python3
"""Measures a caustics strip the way FINDINGS-RE section 82.2 describes Bedrock's own texture.

Each measure follows the section's definitions: "line" texels are the top 12 % of the values, the
"ridge" the top 20 % of the 3 by 3 box-blurred field, a cell interior more than 2 texels from a line
texel, cells the 5 by 5 minima of a Gaussian blur of sigma 2. Every frame wraps at its edges.

    python3 tools/caustics/measure.py src/main/resources/assets/mcaddon/textures/misc/caustics.png
"""

from __future__ import annotations

import argparse
import math
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image

# Bedrock's numbers from FINDINGS-RE 82.2, for the side by side column; its local sd over mean is
# the middle of the section's six brightness bins.
BEDROCK = {
    "zero share": 0.179, "mean": 0.0706, "median": 0.0314, "q90": 0.184, "q99": 0.522, "max": 0.976,
    "local sd/mean": 1.12, "high-pass share": 0.65, "ridge CV": 0.91, "line ends": 0.49,
    "line pieces/frame": 43, "line piece median": 1.5, "cells/frame": 11.3, "spectrum k1-3": 0.083,
    "spectrum peak ring": 0.098, "corr lag 1": 0.91, "corr lag 4": 0.56, "corr lag 32": -0.02,
    "axial brightest neighbour": 0.60, "interior mean": 0.025, "interior zero": 0.28,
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


def pieces(mask: np.ndarray) -> list[int]:
    """Sizes of the 8-connected pieces of a mask on a wrapping frame."""
    size = mask.shape[0]
    seen = np.zeros_like(mask)
    sizes = []
    for y, x in zip(*np.nonzero(mask)):
        if seen[y, x]:
            continue
        seen[y, x] = True
        open_ = deque([(y, x)])
        count = 0
        while open_:
            cy, cx = open_.popleft()
            count += 1
            for dy in (-1, 0, 1):
                for dx in (-1, 0, 1):
                    ny, nx = (cy + dy) % size, (cx + dx) % size
                    if mask[ny, nx] and not seen[ny, nx]:
                        seen[ny, nx] = True
                        open_.append((ny, nx))
        sizes.append(count)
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
    return out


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
