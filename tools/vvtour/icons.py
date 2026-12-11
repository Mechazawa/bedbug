"""Icons of the Bedbug Vibrant Visuals tour add-on, painted from nothing.

`ICONS` lists (resource pack path, size, painter) and `pack_icon` paints the 256 pixel
pack icon. Scene pictures are painted in unit coordinates (u right, v down) and
supersampled; the book item is hard pixel art.
"""
import math

Colour = tuple[int, int, int, int]
Rgb = tuple[float, float, float]


def clamp(value: float, low: float = 0.0, high: float = 1.0) -> float:
    return max(low, min(high, value))


def sstep(edge0: float, edge1: float, value: float) -> float:
    t = clamp((value - edge0) / (edge1 - edge0))
    return t * t * (3 - 2 * t)


def mix(first: Rgb, second: Rgb, t: float) -> Rgb:
    t = clamp(t)
    return (first[0] + (second[0] - first[0]) * t,
            first[1] + (second[1] - first[1]) * t,
            first[2] + (second[2] - first[2]) * t)


def scale(colour: Rgb, factor: float) -> Rgb:
    return (colour[0] * factor, colour[1] * factor, colour[2] * factor)


def hsh(x: float, y: float, salt: int = 0) -> float:
    value = (int(x) * 374761393 + int(y) * 668265263 + salt * 2147483647) & 0xFFFFFFFF
    value = ((value ^ (value >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((value ^ (value >> 16)) & 0xFFFF) / 65535.0


def disc(u: float, v: float, centre_u: float, centre_v: float, radius: float, soft: float = 0.012) -> float:
    distance = math.hypot(u - centre_u, v - centre_v)
    return 1 - sstep(radius - soft, radius + soft, distance)


def box(u: float, v: float, left: float, top: float, right: float, bottom: float, soft: float = 0.008) -> float:
    inside_u = sstep(left - soft, left + soft, u) * (1 - sstep(right - soft, right + soft, u))
    inside_v = sstep(top - soft, top + soft, v) * (1 - sstep(bottom - soft, bottom + soft, v))
    return inside_u * inside_v


def segment(u: float, v: float, from_u: float, from_v: float, to_u: float, to_v: float,
            width: float, soft: float = 0.01) -> float:
    delta_u, delta_v = to_u - from_u, to_v - from_v
    t = clamp(((u - from_u) * delta_u + (v - from_v) * delta_v) / (delta_u ** 2 + delta_v ** 2))
    distance = math.hypot(u - (from_u + delta_u * t), v - (from_v + delta_v * t))
    return 1 - sstep(width - soft, width + soft, distance)


def ellipse(u: float, v: float, centre_u: float, centre_v: float, radius_u: float, radius_v: float,
            soft: float = 0.1) -> float:
    distance = math.hypot((u - centre_u) / radius_u, (v - centre_v) / radius_v)
    return 1 - sstep(1 - soft, 1 + soft, distance)


def over(base: Rgb, colour: Rgb, alpha: float) -> Rgb:
    return mix(base, colour, alpha)


# Scenes -------------------------------------------------------------------------------

def scene_shadows(u: float, v: float) -> Rgb:
    horizon = 0.5
    sky = mix((255, 222, 160), (140, 188, 240), v / horizon)
    colour = over(sky, (255, 250, 210), disc(u, v, 0.1, 0.18, 0.12, 0.1) * 0.5)
    colour = over(colour, (255, 252, 225), disc(u, v, 0.1, 0.18, 0.045))
    if v >= horizon:
        grass = mix((110, 182, 74), (58, 128, 58), (v - horizon) / 0.5)
        grass = scale(grass, 0.93 + 0.14 * hsh(u * 40, v * 40))
        shadow = max(ellipse(u, v, 0.64, 0.75, 0.27, 0.075),
                     segment(u, v, 0.29, 0.6, 0.5, 0.71, 0.022))
        dark = (grass[0] * 0.45, grass[1] * 0.55, grass[2] * 0.9 + 30)
        colour = over(grass, dark, shadow * 0.9)
    colour = over(colour, (112, 78, 46), box(u, v, 0.26, 0.3, 0.31, 0.6))
    canopy = max(disc(u, v, 0.285, 0.24, 0.14), disc(u, v, 0.19, 0.31, 0.09), disc(u, v, 0.38, 0.31, 0.09))
    leaf = mix((86, 164, 60), (40, 100, 48), (u - 0.15) * 3 + (v - 0.15) * 1.5)
    leaf = over(leaf, (150, 210, 90), disc(u, v, 0.23, 0.2, 0.06) * 0.6)
    return over(colour, leaf, canopy)


def scene_noon(u: float, v: float) -> Rgb:
    colour = mix((40, 110, 220), (150, 205, 250), v)
    colour = over(colour, (255, 255, 235), disc(u, v, 0.5, 0.32, 0.26, 0.2) * 0.35)
    colour = over(colour, (255, 252, 215), disc(u, v, 0.5, 0.32, 0.12))
    for centre_u, centre_v, size in ((0.2, 0.7, 1.0), (0.72, 0.78, 0.8), (0.88, 0.5, 0.5)):
        cloud = max(disc(u, v, centre_u, centre_v, 0.07 * size), disc(u, v, centre_u + 0.08 * size, centre_v + 0.01, 0.06 * size),
                    disc(u, v, centre_u - 0.08 * size, centre_v + 0.02, 0.05 * size),
                    box(u, v, centre_u - 0.12 * size, centre_v + 0.02, centre_u + 0.13 * size, centre_v + 0.07 * size))
        colour = over(colour, mix((255, 255, 255), (205, 222, 245), (v - centre_v) * 4), cloud)
    return colour


def scene_sunset(u: float, v: float) -> Rgb:
    horizon = 0.64
    stops = [(0.0, (40, 30, 90)), (0.3, (120, 54, 130)), (0.5, (236, 100, 110)), (0.64, (255, 176, 90))]
    colour = stops[-1][1]
    for index in range(len(stops) - 1):
        if stops[index][0] <= v <= stops[index + 1][0]:
            colour = mix(stops[index][1], stops[index + 1][1], (v - stops[index][0]) / (stops[index + 1][0] - stops[index][0]))
    colour = over(colour, (255, 190, 110), disc(u, v, 0.5, horizon, 0.3, 0.25) * 0.55)
    colour = over(colour, (255, 236, 160), disc(u, v, 0.5, horizon, 0.15) * (v < horizon))
    hill = 0.74 - 0.08 * math.exp(-((u - 0.2) / 0.22) ** 2) - 0.04 * math.exp(-((u - 0.85) / 0.2) ** 2)
    return over(colour, (30, 20, 50), sstep(hill - 0.01, hill + 0.01, v))


def scene_night(u: float, v: float) -> Rgb:
    colour = mix((8, 12, 44), (34, 44, 100), v)
    cell_u, cell_v = int(u * 12), int(v * 12)
    if hsh(cell_u, cell_v, 3) > 0.9:
        star_u, star_v = (cell_u + 0.2 + 0.6 * hsh(cell_u, cell_v, 4)) / 12, (cell_v + 0.2 + 0.6 * hsh(cell_u, cell_v, 5)) / 12
        colour = over(colour, (255, 255, 235), disc(u, v, star_u, star_v, 0.02, 0.012))
    colour = over(colour, (150, 170, 230), disc(u, v, 0.62, 0.38, 0.2, 0.14) * 0.25)
    moon = disc(u, v, 0.62, 0.38, 0.14) * (1 - disc(u, v, 0.7, 0.33, 0.12))
    return over(colour, (240, 238, 215), moon)


def scene_shafts(u: float, v: float) -> Rgb:
    colour = mix((14, 16, 28), (28, 30, 46), v)
    for start, width in ((0.3, 0.07), (0.62, 0.05)):
        centre = start + 0.3 * v
        beam = 1 - sstep(width * (0.8 + v), width * (1.2 + v), abs(u - centre))
        colour = over(colour, (235, 240, 255), beam * (1 - v) ** 0.8 * 0.65)
    return over(colour, (10, 10, 18), 1 - sstep(0.03, 0.1, v) + sstep(0.9, 0.97, v) * 0.6)


def tree(u: float, v: float, centre: float, top: float, height: float, width: float) -> float:
    spread = clamp((v - top) / height)
    return float(0 <= v - top <= height and abs(u - centre) < width * spread * 0.5 + 0.004)


def scene_fog(u: float, v: float) -> Rgb:
    colour = mix((196, 214, 226), (226, 234, 238), v)
    layers = ((0.30, 0.34, 0.45, 0.14, 150, 0.45), (0.65, 0.5, 0.45, 0.17, 105, 0.45), (0.15, 0.55, 0.42, 0.2, 60, 0.0))
    for index, (offset, top, height, width, grey, mist) in enumerate(layers):
        for k in range(3):
            centre = (offset + 0.38 * k) % 1.0 if index < 2 else (offset + 0.46 * k) % 1.0
            if tree(u, v, centre, top - 0.06 * (k % 2), height, width * (1 + 0.15 * k)):
                colour = (grey, grey + 12, grey + 16)
        if mist:
            colour = over(colour, (225, 232, 236), mist + 0.35 * sstep(top + 0.05, top + height, v))
    return over(colour, (230, 236, 240), 0.5 * sstep(0.75, 1.0, v))


def scene_lagoon(u: float, v: float) -> Rgb:
    shore = 0.5 - u * 0.9 + 0.04 * math.sin(v * 14)
    depth = clamp((v - shore) / 0.9)
    water = mix((110, 236, 218), (14, 120, 176), depth ** 0.7)
    wave = math.sin(u * 30 + math.sin(v * 10) * 2) * math.sin(v * 26 - u * 6)
    water = over(water, (235, 255, 252), sstep(0.7, 0.92, wave) * 0.75)
    colour = over(water, (250, 255, 252), (1 - sstep(0.0, 0.06, abs(v - shore - 0.04))) * 0.7)
    sand = scale((238, 214, 158), 0.94 + 0.1 * hsh(u * 40, v * 40))
    return over(colour, sand, 1 - sstep(-0.01, 0.01, v - shore))


def scene_underwater(u: float, v: float) -> Rgb:
    surface = 0.2 + 0.035 * math.sin(u * 18) + 0.02 * math.sin(u * 40 + 1)
    below = sstep(surface - 0.01, surface + 0.01, v)
    depth = clamp((v - surface) / 0.8)
    colour = mix((70, 190, 230), (6, 36, 100), depth ** 0.7)
    cells = abs(math.sin(u * 24 + math.sin(v * 14) * 2) * math.sin(v * 22 + math.sin(u * 10) * 2))
    colour = over(colour, (200, 250, 255), sstep(0.8, 0.97, cells) * (1 - depth) * 0.9)
    window = mix((255, 255, 250), (190, 238, 255), v / max(surface, 0.01))
    return over(window, colour, below)


def scene_reflections(u: float, v: float) -> Rgb:
    horizon = 0.5
    sample_v = v if v < horizon else 2 * horizon - v
    if sample_v < 0.08:
        wall = (60, 66, 80)
    else:
        wall = (214, 52, 56) if int(u * 4 + 0.001) % 2 == 0 else (244, 240, 232)
        wall = scale(wall, 0.85 + 0.15 * sample_v / horizon)
    if v < horizon:
        return wall
    floor = mix((30, 34, 48), wall, 0.55 * (1 - (v - horizon) / 0.5) + 0.1)
    floor = over(floor, (255, 255, 255), sstep(0.9, 1.0, math.sin((u - v) * 9)) * 0.18)
    return over(floor, (255, 255, 255), 1 - sstep(0.0, 0.015, v - horizon) if v - horizon < 0.015 else 0.0)


def shaded_sphere(u: float, v: float, centre_u: float, centre_v: float, radius: float,
                  dark: Rgb, mid: Rgb, light: Rgb, shine: float) -> tuple[Rgb, float]:
    offset_u, offset_v = (u - centre_u) / radius, (v - centre_v) / radius
    squared = offset_u ** 2 + offset_v ** 2
    alpha = 1 - sstep(0.93, 1.0, math.sqrt(squared))
    if alpha <= 0:
        return dark, 0.0
    depth = math.sqrt(max(0.0, 1 - squared))
    lambert = clamp(-0.5 * offset_u - 0.6 * offset_v + 0.65 * depth)
    colour = mix(dark, mid, sstep(0.0, 0.6, lambert))
    colour = mix(colour, light, sstep(0.55, 1.0, lambert))
    specular = clamp(1 - math.hypot(offset_u + 0.35, offset_v + 0.4) / 0.28) ** 1.5 * shine
    return over(colour, (255, 255, 255), specular), alpha


def scene_materials(u: float, v: float) -> Rgb:
    colour = mix((28, 30, 44), (52, 54, 72), v)
    colour = over(colour, (60, 64, 90), box(u, v, 0, 0.82, 1, 1))
    spheres = ((0.24, 0.55, 0.19, (120, 80, 10), (226, 170, 40), (255, 236, 150), 0.95),
               (0.5, 0.35, 0.17, (96, 38, 20), (196, 98, 56), (246, 168, 118), 0.6),
               (0.76, 0.58, 0.18, (30, 90, 150), (90, 210, 230), (240, 255, 255), 0.5))
    glow = disc(u, v, 0.76, 0.58, 0.3, 0.3) * 0.45
    colour = over(colour, (80, 220, 240), glow)
    for centre_u, centre_v, radius, dark, mid, light, shine in spheres:
        sphere, alpha = shaded_sphere(u, v, centre_u, centre_v, radius, dark, mid, light, shine)
        colour = over(colour, sphere, alpha)
    return colour


def scene_lights(u: float, v: float) -> Rgb:
    colour = mix((10, 12, 34), (22, 20, 50), v)
    distance = math.hypot((u - 0.5) * 1.1, v - 0.55)
    colour = over(colour, (255, 160, 60), math.exp(-distance * 5.5) * 0.85)
    colour = over(colour, (60, 58, 70), segment(u, v, 0.5, 0.06, 0.5, 0.24, 0.015))
    colour = over(colour, (46, 42, 54), box(u, v, 0.32, 0.24, 0.68, 0.31))
    colour = over(colour, (46, 42, 54), box(u, v, 0.32, 0.78, 0.68, 0.84))
    body = box(u, v, 0.35, 0.31, 0.65, 0.78)
    flame = mix((255, 150, 40), (255, 244, 170), 1 - clamp(math.hypot((u - 0.5) * 1.4, v - 0.55) / 0.26))
    colour = over(colour, flame, body)
    colour = over(colour, (50, 44, 56), max(box(u, v, 0.485, 0.31, 0.515, 0.78), box(u, v, 0.35, 0.52, 0.65, 0.54)) * 0.6)
    return colour


def scene_cave(u: float, v: float) -> Rgb:
    rock = scale((70, 62, 58), 0.7 + 0.5 * hsh(u * 24, v * 24) * 0.6 + 0.3 * hsh(u * 8, v * 8, 2))
    opening = ellipse(u, v, 0.5, 0.52, 0.3, 0.38, 0.12)
    centre = 1 - clamp(math.hypot((u - 0.5) / 0.3, (v - 0.52) / 0.38))
    inside = mix((22, 22, 30), (225, 242, 255), sstep(0.15, 0.85, centre) ** 1.2)
    colour = over(rock, inside, opening)
    rim = ellipse(u, v, 0.5, 0.52, 0.34, 0.42, 0.1) - opening
    return over(colour, (30, 26, 28), clamp(rim) * 0.7)


def scene_rain(u: float, v: float) -> Rgb:
    colour = mix((70, 78, 94), (126, 136, 150), v)
    column = u * 8 + v * 2
    cell = int(column)
    offset = hsh(cell, 7)
    streak = (1 - sstep(0.05, 0.09, abs(column - cell - 0.5))) * float(((v * 4 + offset) % 1.0) < 0.4)
    colour = over(colour, (210, 226, 245), streak * sstep(0.2, 0.3, v))
    clouds = max(disc(u, v, 0.2, 0.14, 0.17), disc(u, v, 0.45, 0.1, 0.2), disc(u, v, 0.72, 0.15, 0.18),
                 disc(u, v, 0.92, 0.1, 0.14), box(u, v, 0.0, 0.0, 1.0, 0.12))
    return over(colour, mix((70, 76, 90), (104, 112, 128), v * 4), clouds)


def scene_snow(u: float, v: float) -> Rgb:
    colour = mix((120, 154, 200), (214, 228, 244), v)
    ground = 0.7 + 0.03 * math.sin(u * 9) + 0.02 * math.sin(u * 23)
    colour = over(colour, mix((250, 252, 255), (206, 220, 240), (v - ground) * 4), sstep(ground - 0.008, ground + 0.008, v))
    for size, salt, radius in ((6, 1, 0.034), (9, 2, 0.022)):
        cell_u, cell_v = int(u * size), int(v * size)
        if hsh(cell_u, cell_v, salt) > 0.55:
            flake_u = (cell_u + 0.25 + 0.5 * hsh(cell_u, cell_v, salt + 10)) / size
            flake_v = (cell_v + 0.25 + 0.5 * hsh(cell_u, cell_v, salt + 20)) / size
            flake = max(disc(u, v, flake_u, flake_v, radius, 0.01),
                        segment(u, v, flake_u - radius * 1.6, flake_v, flake_u + radius * 1.6, flake_v, 0.006),
                        segment(u, v, flake_u, flake_v - radius * 1.6, flake_u, flake_v + radius * 1.6, 0.006))
            colour = over(colour, (255, 255, 255), flake)
    return colour


# Symbols ------------------------------------------------------------------------------

SYMBOL_FACE = (240, 244, 255)
SYMBOL_ACCENT = (255, 200, 70)


def symbol_base(u: float, v: float) -> Rgb:
    return mix((52, 60, 96), (26, 30, 58), v * 0.9 + (u - 0.5) * 0.3)


def arrow(u: float, v: float, direction: int) -> float:
    local = u if direction > 0 else 1 - u
    shaft = box(u, v, 0.22, 0.43, 0.56, 0.57) if direction > 0 else box(u, v, 0.44, 0.43, 0.78, 0.57)
    head = float(0.56 <= local <= 0.8 and abs(v - 0.5) < (0.8 - local) / 0.24 * 0.23)
    return max(shaft, head)


def symbol_next(u: float, v: float) -> Rgb:
    return over(symbol_base(u, v), SYMBOL_FACE, arrow(u, v, 1))


def symbol_previous(u: float, v: float) -> Rgb:
    return over(symbol_base(u, v), SYMBOL_FACE, arrow(u, v, -1))


def symbol_menu(u: float, v: float) -> Rgb:
    colour = symbol_base(u, v)
    for row in (0.3, 0.5, 0.7):
        colour = over(colour, SYMBOL_ACCENT, disc(u, v, 0.26, row, 0.045))
        colour = over(colour, SYMBOL_FACE, box(u, v, 0.38, row - 0.045, 0.76, row + 0.045))
    return colour


def symbol_leave(u: float, v: float) -> Rgb:
    colour = symbol_base(u, v)
    frame = box(u, v, 0.18, 0.2, 0.5, 0.8) - box(u, v, 0.25, 0.27, 0.5, 0.73) * 1.0
    colour = over(colour, SYMBOL_FACE, clamp(frame))
    colour = over(colour, SYMBOL_ACCENT, box(u, v, 0.36, 0.46, 0.66, 0.54))
    head = float(0.66 <= u <= 0.84 and abs(v - 0.5) < (0.84 - u) / 0.18 * 0.15)
    return over(colour, SYMBOL_ACCENT, head)


# Frames and supersampling -------------------------------------------------------------

def tile(scene, size: int = 32, samples: int = 3):
    radius = 4.5

    def rounded_distance(px: float, py: float) -> float:
        half = size / 2
        dx, dy = abs(px - half) - (half - radius), abs(py - half) - (half - radius)
        return math.hypot(max(dx, 0), max(dy, 0)) + min(max(dx, dy), 0) - radius

    def paint(x: int, y: int) -> Colour:
        red = green = blue = covered = 0.0
        for j in range(samples):
            for i in range(samples):
                px, py = x + (i + 0.5) / samples, y + (j + 0.5) / samples
                distance = rounded_distance(px, py)
                if distance > 0:
                    continue
                colour = scene(px / size, py / size)
                if distance > -1.15:
                    colour = scale(colour, 0.5)
                red += colour[0]
                green += colour[1]
                blue += colour[2]
                covered += 1
        if not covered:
            return (0, 0, 0, 0)
        return (round(clamp(red / covered, 0, 255)), round(clamp(green / covered, 0, 255)),
                round(clamp(blue / covered, 0, 255)), round(255 * covered / samples ** 2))

    return paint


# Guide book item ----------------------------------------------------------------------

def guide_pixels() -> dict[tuple[int, int], Colour]:
    outline, spine, spine_band = (24, 16, 40, 255), (38, 30, 84, 255), (226, 170, 50, 255)
    cover, cover_light = (66, 58, 128, 255), (92, 84, 160, 255)
    gold, gold_light = (236, 184, 56, 255), (255, 236, 140, 255)
    page, page_shade = (240, 230, 204, 255), (206, 192, 160, 255)
    ray = (255, 146, 70, 255)
    pixels: dict[tuple[int, int], Colour] = {}
    for y in range(1, 16):
        for x in range(2, 15):
            pixels[(x, y)] = outline
    for y in range(2, 14):
        for x in range(3, 13):
            pixels[(x, y)] = spine if x < 5 else cover
    for y in range(3, 13):
        for x in range(5, 12):
            if hsh(x, y, 9) > 0.9:
                pixels[(x, y)] = cover_light
    for x in range(5, 12):
        pixels[(x, 3)] = cover_light
    for y in (4, 11):
        pixels[(3, y)] = spine_band
        pixels[(4, y)] = spine_band
    for x in range(5, 13):
        pixels[(x, 2)] = gold
        pixels[(x, 13)] = gold
    for y in range(2, 14):
        pixels[(12, y)] = gold
    for y in range(2, 14):
        pixels[(13, y)] = page if y % 2 else page_shade
    for x in range(4, 14):
        pixels[(x, 14)] = page if x % 2 else page_shade
    pixels[(8, 7)] = gold_light
    for offset in ((-1, 0), (1, 0), (0, -1), (0, 1)):
        pixels[(8 + offset[0], 7 + offset[1])] = gold
    for offset in ((-2, -2), (2, -2), (-2, 2), (2, 2)):
        pixels[(8 + offset[0], 7 + offset[1])] = ray
    pixels[(8, 4)] = ray
    pixels[(8, 10)] = ray
    pixels[(5, 7)] = ray
    pixels[(11, 7)] = ray
    return pixels


GUIDE_PIXELS = guide_pixels()


def guide(x: int, y: int) -> Colour:
    return GUIDE_PIXELS.get((x, y), (0, 0, 0, 0))


# Pack icon ----------------------------------------------------------------------------

HORIZON = 0.62
SKY_STOPS = [(0.0, (12, 22, 72)), (0.25, (44, 50, 118)), (0.45, (150, 80, 130)),
             (0.56, (246, 130, 90)), (0.62, (255, 208, 120))]


def sky_colour(v: float) -> Rgb:
    for index in range(len(SKY_STOPS) - 1):
        low, high = SKY_STOPS[index], SKY_STOPS[index + 1]
        if v <= high[0]:
            return mix(low[1], high[1], (v - low[0]) / (high[0] - low[0]))
    return SKY_STOPS[-1][1]


def hill_height(u: float) -> float:
    return 0.085 * math.exp(-((u - 0.22) / 0.13) ** 2) + 0.025 * math.exp(-((u - 0.82) / 0.2) ** 2)


def pack_scene(u: float, v: float) -> Rgb:
    sun_u, sun_v = 0.5, 0.545
    if v < HORIZON:
        colour = sky_colour(v)
        distance = math.hypot(u - sun_u, v - sun_v)
        colour = over(colour, (255, 190, 100), math.exp(-distance * 5.5) * 0.7)
        colour = over(colour, (255, 232, 160), math.exp(-distance * 14) * 0.8)
        angle = math.atan2(v - sun_v, u - sun_u)
        rays = (0.5 + 0.5 * math.cos(angle * 11 + 0.4)) ** 6
        colour = over(colour, (255, 214, 140), rays * math.exp(-distance * 3.2) * 0.35)
        colour = over(colour, (255, 248, 214), 1 - sstep(0.04, 0.052, distance))
    else:
        depth = (v - HORIZON) / (1 - HORIZON)
        colour = mix((236, 130, 100), (8, 28, 66), depth ** 0.6)
        ripple = math.sin(v * 380 + math.sin(u * 20) * 2) * 0.5 + 0.5
        colour = scale(colour, 0.9 + 0.2 * ripple * (0.3 + depth))
        band = int(v * 130)
        jitter = (hsh(band, 1) - 0.5) * 0.03
        half_width = 0.01 + 0.05 * depth ** 0.8
        dash = float(hsh(band, 2) > 0.35) * (1 - sstep(half_width * 0.6, half_width, abs(u - sun_u - jitter)))
        colour = over(colour, (255, 226, 150), dash * (1 - depth * 0.55) * 0.9)
    height = hill_height(u)
    silhouette = (8, 12, 28)
    hill = sstep(HORIZON - height - 0.003, HORIZON - height + 0.003, v)
    hill *= 1 - sstep(HORIZON + 0.004, HORIZON + 0.01, v)
    colour = over(colour, silhouette, hill if height > 0.004 else 0.0)
    top = HORIZON - hill_height(0.22)
    trunk = box(u, v, 0.213, top - 0.07, 0.227, top + 0.005, 0.003)
    crown = max(disc(u, v, 0.22, top - 0.085, 0.04, 0.004), disc(u, v, 0.195, top - 0.055, 0.028, 0.004),
                disc(u, v, 0.247, top - 0.058, 0.03, 0.004))
    return over(colour, silhouette, max(trunk, crown))


def pack_icon(x: int, y: int) -> tuple:
    samples = 3
    red = green = blue = 0.0
    for j in range(samples):
        for i in range(samples):
            colour = pack_scene((x + (i + 0.5) / samples) / 256, (y + (j + 0.5) / samples) / 256)
            red += colour[0]
            green += colour[1]
            blue += colour[2]
    count = samples * samples
    return (round(clamp(red / count, 0, 255)), round(clamp(green / count, 0, 255)),
            round(clamp(blue / count, 0, 255)), 255)


SCENES = {
    "shadows": scene_shadows, "noon": scene_noon, "sunset": scene_sunset, "night": scene_night,
    "shafts": scene_shafts, "fog": scene_fog, "lagoon": scene_lagoon, "underwater": scene_underwater,
    "reflections": scene_reflections, "materials": scene_materials, "lights": scene_lights,
    "cave": scene_cave, "rain": scene_rain, "snow": scene_snow,
    "next": symbol_next, "previous": symbol_previous, "menu": symbol_menu, "leave": symbol_leave,
}

ICONS = [("textures/items/guide.png", 16, guide)] + [
    (f"textures/vvtour/ui/{name}.png", 32, tile(scene)) for name, scene in SCENES.items()]


if __name__ == "__main__":
    import sys
    from pathlib import Path

    sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "testpack"))
    from build import png

    target = Path(sys.argv[1])
    target.mkdir(parents=True, exist_ok=True)
    for path, size, painter in ICONS:
        (target / Path(path).name).write_bytes(png(size, size, painter))
    (target / "pack_icon.png").write_bytes(png(256, 256, pack_icon))
