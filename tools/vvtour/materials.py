"""The tour's own blocks with texture sets, painted from nothing.

Each `Material` paints a 16 by 16 colour layer, a metalness, emissive and roughness layer, and a
height field that becomes the normal map. Bedrock reads a normal map's green channel as pointing
down the image, so a slope rising toward the bottom of the image writes green under the middle.
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Callable

SIZE = 16
Rgb = tuple[int, int, int]


def noise(x: int, y: int, salt: int) -> float:
    """A repeatable value from 0 to 1 for each texel."""
    value = (x * 374761393 + y * 668265263 + salt * 982451653) & 0xFFFFFFFF
    value = ((value ^ (value >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((value ^ (value >> 16)) & 0xFFFF) / 65535.0


def shade(colour: Rgb, factor: float) -> Rgb:
    return tuple(max(0, min(255, round(channel * factor))) for channel in colour)


def blend(first: Rgb, second: Rgb, amount: float) -> Rgb:
    return tuple(round(a + (b - a) * amount) for a, b in zip(first, second))


@dataclass(frozen=True)
class Material:
    """A block of the tour: its identifier's last part, its painters and how strongly it glows."""
    name: str
    colour: Callable[[int, int], Rgb]
    mer: Callable[[int, int], Rgb]
    height: Callable[[int, int], float]
    light: int = 0
    bump: float = 3.0

    def colour_texel(self, x: int, y: int) -> tuple[int, int, int, int]:
        return (*self.colour(x, y), 255)

    def mer_texel(self, x: int, y: int) -> tuple[int, int, int, int]:
        return (*self.mer(x, y), 255)

    def normal_texel(self, x: int, y: int) -> tuple[int, int, int, int]:
        along_u = (self.height((x + 1) % SIZE, y) - self.height((x - 1) % SIZE, y)) * self.bump / 2
        along_v = (self.height(x, (y + 1) % SIZE) - self.height(x, (y - 1) % SIZE)) * self.bump / 2
        length = math.sqrt(along_u * along_u + along_v * along_v + 1)
        return (round(127.5 + 127.5 * -along_u / length), round(127.5 + 127.5 * -along_v / length),
                round(127.5 + 127.5 / length), 255)


def flat(x: int, y: int) -> float:
    return 0.0


# Polished brass: a warm metal, smooth, with faint swirls of polish.
def brass_colour(x: int, y: int) -> Rgb:
    swirl = 0.5 + 0.5 * math.sin((x * 0.9 + y * 0.4) + 2 * math.sin(y * 0.7))
    return blend((196, 150, 62), (232, 196, 110), 0.35 * swirl + 0.15 * noise(x, y, 1))


def brass_mer(x: int, y: int) -> Rgb:
    return (255, 0, round(46 + 26 * noise(x, y, 2)))


def brass_height(x: int, y: int) -> float:
    edge = x in (0, SIZE - 1) or y in (0, SIZE - 1)
    return 0.0 if edge else 0.25


# Brushed steel: grey metal with streaks along the rows, each row as rough as its brushing.
def steel_colour(x: int, y: int) -> Rgb:
    streak = noise(0, y, 3) * 0.6 + noise(x // 4, y, 4) * 0.4
    return shade((168, 174, 182), 0.86 + 0.2 * streak)


def steel_mer(x: int, y: int) -> Rgb:
    return (255, 0, round(92 + 70 * noise(0, y, 5)))


def steel_height(x: int, y: int) -> float:
    return 0.08 * noise(0, y, 6)


# Patina tiles: four copper tiles a block, green where the weather reached the grout.
def tile_edge(x: int, y: int) -> int:
    """Texels from the nearest grout line of a 2 by 2 tiling."""
    local_x, local_y = x % 8, y % 8
    return min(local_x, 7 - local_x, local_y, 7 - local_y)


def patina_amount(x: int, y: int) -> float:
    edge = tile_edge(x, y)
    return max(0.0, min(1.0, (1.6 - edge) / 1.6 + 0.45 * (noise(x, y, 7) - 0.5)))


def tiles_colour(x: int, y: int) -> Rgb:
    copper = blend((184, 98, 60), (226, 140, 92), noise(x, y, 8) * 0.5 + 0.2 * ((x + y) % 8 < 2))
    return blend(copper, (78, 168, 140), patina_amount(x, y))


def tiles_mer(x: int, y: int) -> Rgb:
    patina = patina_amount(x, y)
    return (round(255 * (1 - patina)), 0, round(62 + 170 * patina))


def tiles_height(x: int, y: int) -> float:
    return min(1.0, tile_edge(x, y) / 1.5)


# Glow crystal: violet and cyan facets that give their own light.
def facet(x: int, y: int) -> float:
    return abs(((x * 3 + y * 5) % 16) - 8) / 8


def crystal_colour(x: int, y: int) -> Rgb:
    return blend((120, 70, 210), (110, 230, 240), facet(x, y) * 0.8 + 0.2 * noise(x, y, 9))


def crystal_mer(x: int, y: int) -> Rgb:
    return (0, round(150 + 105 * facet(x, y)), round(30 + 30 * noise(x, y, 10)))


def crystal_height(x: int, y: int) -> float:
    return facet(x, y)


# Glazed tile: white ceramic with a blue painted pattern, glossy, with sunken grout.
def glazed_colour(x: int, y: int) -> Rgb:
    if x % 8 == 0 or y % 8 == 0:
        return (176, 172, 164)
    local_x, local_y = x % 8 - 4, y % 8 - 4
    painted = abs(local_x) + abs(local_y) == 2 or (local_x == 0 and local_y == 0)
    return (46, 92, 186) if painted else shade((238, 236, 228), 0.97 + 0.05 * noise(x, y, 11))


def glazed_mer(x: int, y: int) -> Rgb:
    grout = x % 8 == 0 or y % 8 == 0
    return (0, 0, 190 if grout else 14)


def glazed_height(x: int, y: int) -> float:
    return 0.0 if x % 8 == 0 or y % 8 == 0 else 0.6


# Mirror stone: black marble with pale veins, polished to a mirror.
def vein(x: int, y: int) -> float:
    along = math.sin(x * 0.55 + 3 * math.sin(y * 0.35)) + math.sin(y * 0.8 - x * 0.2)
    return max(0.0, 1 - abs(along) * 5)


def mirror_colour(x: int, y: int) -> Rgb:
    return blend(shade((24, 24, 30), 0.95 + 0.1 * noise(x, y, 12)), (150, 150, 162), 0.25 * vein(x, y))


def mirror_mer(x: int, y: int) -> Rgb:
    return (0, 0, round(6 + 8 * noise(x, y, 13)))


# Carved stone: warm sandstone cut in a deep diamond relief, matte.
def relief(x: int, y: int) -> float:
    local_x, local_y = x % 8 - 3.5, y % 8 - 3.5
    return max(0.0, 1 - (abs(local_x) + abs(local_y)) / 5)


def carved_colour(x: int, y: int) -> Rgb:
    return shade(blend((196, 160, 112), (220, 190, 140), noise(x, y, 14)), 0.75 + 0.3 * relief(x, y))


def carved_mer(x: int, y: int) -> Rgb:
    return (0, 0, round(215 + 30 * noise(x, y, 15)))


MATERIALS = (
    Material("polished_brass", brass_colour, brass_mer, brass_height),
    Material("brushed_steel", steel_colour, steel_mer, steel_height),
    Material("patina_tiles", tiles_colour, tiles_mer, tiles_height),
    Material("glow_crystal", crystal_colour, crystal_mer, crystal_height, light=12),
    Material("glazed_tile", glazed_colour, glazed_mer, glazed_height),
    Material("mirror_stone", mirror_colour, mirror_mer, flat),
    Material("carved_stone", carved_colour, carved_mer, relief, bump=5.0),
)
