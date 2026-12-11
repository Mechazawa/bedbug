"""Pack icons drawn as pixel art on a small grid and enlarged without smoothing.

An icon is a square grid of colours, drawn from character rows, and `enlarged` turns it into the
`paint(x, y)` that `build.png` takes at `ICON_SIZE`, every grid cell a solid block of pixels. The
test packs share `badge`: a framed square in a colour of their own around a symbol of their own.
"""

Colour = tuple[int, int, int, int]
Grid = list[list[Colour]]

ICON_SIZE = 256


def rgb(red: int, green: int, blue: int) -> Colour:
    return (red, green, blue, 255)


def filled(size: int, colour: Colour) -> Grid:
    return [[colour] * size for _ in range(size)]


def stamp(grid: Grid, rows: list[str], palette: dict[str, Colour], left: int, top: int) -> None:
    """Draws the rows with their top left cell at (left, top). A symbol missing from the palette leaves
    the cell under it alone."""
    for dy, row in enumerate(rows):
        for dx, symbol in enumerate(row):
            if symbol in palette:
                grid[top + dy][left + dx] = palette[symbol]


def outlined(grid: Grid, rows: list[str], left: int, top: int, outline: Colour) -> None:
    """Puts the outline colour in every cell beside the drawn cells of the rows that the rows leave
    empty, so a symbol stands apart from what is behind it."""
    drawn = {(left + dx, top + dy) for dy, row in enumerate(rows) for dx, symbol in enumerate(row)
             if symbol not in " ."}
    border = {(x + dx, y + dy) for x, y in drawn for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))} - drawn
    for x, y in border:
        if 0 <= y < len(grid) and 0 <= x < len(grid[y]):
            grid[y][x] = outline


def enlarged(grid: Grid, size: int = ICON_SIZE):
    """The grid as a painter of a size-by-size image, each cell a square block of pixels."""
    factor = size // len(grid)
    return lambda x, y: grid[y // factor][x // factor]


def badge(background: Colour, dark: Colour, light: Colour, symbol: list[str],
          palette: dict[str, Colour], scale: int = 1) -> Grid:
    """A 32 by 32 framed square in the background colour, its symbol drawn at the scale, outlined in
    the dark colour and centred on it."""
    size = 32
    rows = ["".join(cell * scale for cell in row) for row in symbol for _ in range(scale)]
    grid = filled(size, background)
    for i in range(size):
        grid[0][i] = grid[size - 1][i] = grid[i][0] = grid[i][size - 1] = dark
    for i in range(1, size - 1):
        grid[1][i] = grid[i][1] = light
        grid[size - 2][i] = grid[i][size - 2] = shaded(background, -24)
    grid[1][size - 2] = grid[size - 2][1] = background
    left = (size - len(rows[0])) // 2
    top = (size - len(rows)) // 2
    outlined(grid, rows, left, top, dark)
    stamp(grid, rows, palette, left, top)
    return grid


def shaded(colour: Colour, amount: int) -> Colour:
    return tuple(max(0, min(255, channel + amount)) for channel in colour[:3]) + (colour[3],)


GLASS = {"#": rgb(236, 244, 248), "g": rgb(176, 214, 230), "x": rgb(120, 214, 96), "X": rgb(70, 160, 62),
         "w": rgb(214, 250, 190)}
FLASK = [
    "...####...",
    "...#gg#...",
    "...#gg#...",
    "..#gggg#..",
    ".#gggggg#.",
    ".#xxxxxx#.",
    "#xxwxxxxx#",
    "#xxxxxwxx#",
    "#XxxxxxxX#",
    "##########",
]
LIGHT = {"#": rgb(244, 244, 236)}
TWO = [
    ".####.",
    "##..##",
    "....##",
    "...##.",
    "..##..",
    ".##...",
    "##....",
    "######",
]
BRACES = [
    "....###..###....",
    "...##......##...",
    "...##......##...",
    "...##......##...",
    "...##......##...",
    "...##......##...",
    ".###........###.",
    ".##..........##.",
    ".###........###.",
    "...##......##...",
    "...##......##...",
    "...##......##...",
    "...##......##...",
    "...##......##...",
    "....###..###....",
]
CHECK = [
    "........#",
    ".......##",
    "......##.",
    "#....##..",
    "##..##...",
    ".####....",
    "..##.....",
]
CUBE_FACES = {"T": rgb(255, 240, 200), "t": rgb(255, 214, 150), "l": rgb(236, 150, 70), "r": rgb(178, 98, 44)}
CUBE = [
    "........TT........",
    "......TTttTT......",
    "....TTttttttTT....",
    "..TTttttttttttTT..",
    "TTttttttttttttttTT",
    "llttttttttttttttrr",
    "llllttttttttttrrrr",
    "llllllttttttrrrrrr",
    "llllllllttrrrrrrrr",
    "lllllllllrrrrrrrrr",
    "lllllllllrrrrrrrrr",
    "lllllllllrrrrrrrrr",
    "lllllllllrrrrrrrrr",
    "lllllllllrrrrrrrrr",
    "..lllllllrrrrrrr..",
    "....lllllrrrrr....",
    "......lllrrr......",
    "........lr........",
]
DOWNLOAD = [
    "...##...",
    "...##...",
    ".######.",
    "..####..",
    "...##...",
    "#......#",
    "#......#",
    "########",
]
UPLOAD = [
    "...##...",
    "..####..",
    ".######.",
    "...##...",
    "...##...",
    "#......#",
    "#......#",
    "########",
]


def themed(red: int, green: int, blue: int, symbol: list[str], palette: dict[str, Colour],
           scale: int = 1) -> Grid:
    """A badge whose frame and outline are shades of one colour."""
    background = rgb(red, green, blue)
    return badge(background, shaded(background, -70), shaded(background, 36), symbol, palette, scale)


TEST_PACK = themed(200, 150, 40, FLASK, GLASS, 2)
SECOND = themed(56, 104, 196, TWO, LIGHT, 2)
MODULES = themed(132, 72, 180, BRACES, LIGHT)
GAMETESTS = themed(40, 150, 96, CHECK, LIGHT, 2)
BLOCK_PROBE = themed(60, 70, 92, CUBE, CUBE_FACES)
SERVED = themed(92, 108, 124, DOWNLOAD, LIGHT, 2)
OTHER_SERVED = themed(36, 140, 150, UPLOAD, LIGHT, 2)
