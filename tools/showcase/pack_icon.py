"""The showcase's pack icon: the rose bedbug seen from above, with a lumen moth in the corner.

Drawn on a 32 by 32 grid in the colours `skins.py` paints the two mobs with.
"""

from pack_icons import Grid, filled, rgb, shaded, stamp
from skins import BEDBUG_VARIANTS, EYE, MOTH_EYE_SPOT, MOTH_WING, MOTH_WING_EDGE

SHELL, HIGHLIGHT, SPOT = (rgb(*colour) for colour in BEDBUG_VARIANTS["bedbug_rose"])
OUTLINE = rgb(48, 18, 32)
SKY = rgb(22, 38, 60)
GROUND = rgb(30, 62, 76)
SHADOW = rgb(20, 44, 56)
HORIZON = 18
SPARKLE = rgb(255, 236, 160)
SPARKLES = ((22, 3), (29, 9), (25, 9), (4, 4), (17, 2))

BEDBUG = [
    "    OO            OO    ",
    "      O          O      ",
    "       O        O       ",
    "       OOOOOOOOOO       ",
    "      OjjjjjjjjjjO      ",
    "      OhwehhhhewhO      ",
    "      OheehhhheehO      ",
    "      OchhheehhhcO      ",
    "    OOOOOOOOOOOOOOOO    ",
    "   OHHHHHHSKKSSSSSSDO   ",
    "LLOHHSSSSSSKKSSSSSSSDOLL",
    " LOHSWWSSSSKKSSSSWWSDOL ",
    "  OHSWVSSSSKKSSSSWVSDO  ",
    "  OHSSSSSSSKKSSSSSSSDO  ",
    "  OHSSSSSSSKKSSSSSSSDO  ",
    "LLOHSSSWWSSKKSSWWSSSDOLL",
    "  OSSSSWVSSKKSSWVSSSDO  ",
    "  OSSSSSSSSKKSSSSSSSDO  ",
    "  OSSSSSSSSKKSSSSSSSDO  ",
    " LOSSWWSSSSKKSSSSWWDDOL ",
    "LLOSSWVSSSSKKSSSSWVDDOLL",
    "  OSSSSSSSSKKSSSSSSDDO  ",
    "  ODDDDDDDDKKDDDDDDDDO  ",
    "   OKKKKKKKKKKKKKKKKO   ",
    "    OOOOOOOOOOOOOOOO    ",
]
HEAD = shaded(SHELL, -56)
BEDBUG_COLOURS = {
    "O": OUTLINE, "S": SHELL, "H": HIGHLIGHT, "D": shaded(SHELL, -40), "K": shaded(SHELL, -84),
    "W": SPOT, "V": shaded(SPOT, -36), "h": HEAD, "j": shaded(HEAD, 34), "c": HIGHLIGHT,
    "w": rgb(255, 255, 255), "e": rgb(*EYE), "L": rgb(104, 46, 66),
}
MOTH = [
    " o   o ",
    "  oBo  ",
    "MMmBmMM",
    "MmyBymM",
    " MmBmM ",
    "  MBM  ",
]
MOTH_COLOURS = {"o": rgb(*MOTH_WING_EDGE), "M": rgb(*MOTH_WING_EDGE), "m": rgb(*MOTH_WING),
                "y": rgb(*MOTH_EYE_SPOT), "B": rgb(92, 62, 112)}


def showcase() -> Grid:
    grid = filled(32, SKY)
    for row in grid[HORIZON:]:
        row[:] = [GROUND] * 32
    grid[29][7:25] = [SHADOW] * 18
    for x, y in SPARKLES:
        grid[y][x] = SPARKLE
    stamp(grid, MOTH, MOTH_COLOURS, 24, 2)
    stamp(grid, BEDBUG, BEDBUG_COLOURS, 4, 4)
    return grid


SHOWCASE = showcase()
