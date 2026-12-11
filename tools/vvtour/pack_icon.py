"""The tour's pack icon: shafts of light fanning up from a square sun setting over water.

Drawn on a 32 by 32 grid: flat bands of sky and water, the shafts one band warmer than the sky they
cross, and the sun's reflection as broken lines narrowing towards the bottom.
"""

import math

from pack_icons import Grid, filled, rgb, stamp

HORIZON = 21
SKY = (rgb(36, 28, 72), rgb(66, 40, 98), rgb(122, 56, 112), rgb(196, 84, 98), rgb(240, 132, 84),
       rgb(255, 180, 96), rgb(255, 214, 120))
SKY_BANDS = (0, 5, 10, 14, 18)
WATER = ((22, rgb(150, 66, 104)), (25, rgb(98, 50, 104)), (28, rgb(62, 38, 92)))
HORIZON_LINE = rgb(232, 120, 100)
SUN = (rgb(255, 246, 200), rgb(255, 214, 120))
SUN_LEFT, SUN_TOP, SUN_SIZE = 16, 14, 8
GLINT = (rgb(255, 222, 140), rgb(246, 160, 96))
SHAFT_LEANS = (-1.25, -0.42, 0.42, 1.25)
SHAFT_HALF_WIDTH = 1.15
SHAFT_TOP = 3
LAND = rgb(26, 18, 44)
ISLAND = [
    "    GG       ",
    "   GGGG      ",
    "  GGGGGG     ",
    "   GTGG      ",
    "    T        ",
    "    T    GG  ",
    "  GGGGG GGGG ",
    " GGGGGGGGGGGG",
]
# Each row of the reflection under the horizon: its left end from the sun's left edge and its width.
REFLECTION = ((-1, 10), (1, 6), None, (0, 8), None, (2, 4), None, (3, 2), None, (2, 4))
RIPPLES = ((13, 24), (14, 24), (25, 26), (26, 26), (14, 29), (15, 29), (25, 30))


def sky_band(y: int) -> int:
    return max(index for index, top in enumerate(SKY_BANDS) if top <= y)


def in_shaft(x: int, y: int) -> bool:
    """True within a shaft's half width of one of the lines leaning up and out from the sun's middle."""
    dx, dy = x + 0.5 - (SUN_LEFT + SUN_SIZE / 2), (SUN_TOP + SUN_SIZE / 2) - (y + 0.5)
    return y >= SHAFT_TOP and dy > 0 and any(abs(dx - lean * dy) / math.hypot(1, lean) < SHAFT_HALF_WIDTH for lean in SHAFT_LEANS)


def tour() -> Grid:
    grid = filled(32, SKY[0])
    for y in range(HORIZON):
        for x in range(32):
            band = sky_band(y)
            grid[y][x] = SKY[band + 2 if in_shaft(x, y) else band]
    grid[HORIZON] = [HORIZON_LINE] * 32
    for top, colour in WATER:
        for y in range(top, 32):
            grid[y] = [colour] * 32
    for y in range(SUN_TOP - 1, HORIZON):
        for x in (SUN_LEFT - 1, SUN_LEFT + SUN_SIZE):
            grid[y][x] = SKY[5]
    grid[SUN_TOP - 1][SUN_LEFT - 1:SUN_LEFT + SUN_SIZE + 1] = [SKY[5]] * (SUN_SIZE + 2)
    for y in range(SUN_TOP, HORIZON):
        for x in range(SUN_LEFT, SUN_LEFT + SUN_SIZE):
            rim = x in (SUN_LEFT, SUN_LEFT + SUN_SIZE - 1) or y == SUN_TOP
            grid[y][x] = SUN[1] if rim else SUN[0]
    for row, line in enumerate(REFLECTION):
        if line:
            left, width = line
            colour = GLINT[0 if row < 4 else 1]
            grid[HORIZON + 1 + row][SUN_LEFT + left:SUN_LEFT + left + width] = [colour] * width
    for x, y in RIPPLES:
        grid[y][x] = GLINT[1]
    stamp(grid, ISLAND, {"G": LAND, "T": LAND}, 1, HORIZON - len(ISLAND))
    return grid


TOUR = tour()
