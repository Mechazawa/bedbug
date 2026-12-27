"""The scenes `bedrock_pair.py` photographs in Bedrock and in Java, from one world seed.

Since 1.18 both editions shape the land from a seed the same way, so a place given by its
coordinates shows the same hills, shores and caves in both. Trees, grass and ores are placed apart
in each edition and differ. Every scene therefore stands at fixed coordinates, with the camera
given as the feet of a spectator (the eyes are 1.62 blocks higher in both editions), and builds what
it needs with commands both editions read the same way: plain block names, `fill` and `setblock`.

The Java half is written as the scene file `CaptureClientGameTest` reads (`java_lines`), and the
Bedrock half as the functions `bedrock_pair.py` writes into its world (`Pair.bedrock_commands`).
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass, field
from pathlib import Path

import scenes

SEED = "12345"

# Bedrock graphics settings every pair is taken with: Vibrant Visuals (`graphics_mode` 2) at the
# qualities the owner's install runs, with the sound off, written into Bedrock's `options.txt` for the run.
# Reflections 3 is the High preset (1 Low, 2 Medium, 3 High, 4 Ultra).
BEDROCK_VIBRANT = {"graphics_mode": "2", "shadow_quality": "3", "cloud_quality": "3", "block_light_quality": "0",
                   "volumetric_fog_quality": "2", "reflections_quality": "3", "bloom_strength": "1",
                   "audio_main": "0"}

# What Bedbug draws in each Java picture: the Bedbug Vibrant shader pack with every Vibrant Visuals part
# on at the qualities Bedrock's half takes (shadows Ultra, volumetric fog Medium, reflections High: the
# third PC tier's Performance preset), at Java's default gamma of 0.5. Ray traced
# reflections are Bedbug's own and have no Bedrock counterpart to compare with. Block Light Quality
# stays at Standard (no point lights) because Bedrock on PC draws none, whatever its own setting says.
JAVA_VIBRANT = ("colour_grading", "sky_scattering", "volumetric_fog", "water", "pbr", "sun_shadows",
                "block_light:standard", "reflections:high", "volumetric_fog:medium")

# Both editions draw the same render distance, which decides where the fog closes the view.
RENDER = 16

# Ticks of one round of Bedrock's clouds: 256 cells of 16 blocks at 0.02 blocks a tick.
CLOUD_ROUND = 204800

# The file beside a run's Bedrock pictures that holds each picture's cloud clock, by pair name.
CLOCKS = "clocks.json"

# The longest Bedrock goes without input while its clouds surely still drift: it stops them for an
# idle player (FINDINGS-RE 116.1).
IDLE_SECONDS = 90


def cloud_clock(opened: float, inputs: list[float], taken: float) -> int | None:
    """The cloud clock of a picture `taken` in a world `opened` at that time, all in seconds: the client
    ticks since, at 20 a second, within one cloud round. None once any stretch between two `inputs`, or
    up to the picture, is over `IDLE_SECONDS`, since the ticks lost in it are not known."""
    times = [opened, *(sent for sent in inputs if sent > opened), taken]
    if any(later - earlier > IDLE_SECONDS for earlier, later in zip(times, times[1:])):
        return None
    return round((taken - opened) * 20) % CLOUD_ROUND


def recorded_clocks(pictures: Path) -> dict[str, int]:
    """The cloud clocks `bedrock_pair.py shoot` recorded in a folder of Bedrock pictures, if any."""
    file = pictures / CLOCKS
    return json.loads(file.read_text()) if file.exists() else {}


OFFSET = re.compile(r"\$\{([xyz])([+-][0-9.]+)?}")


@dataclass(frozen=True)
class Pair:
    """One scene: where the camera stands, when, and what is built there first."""
    tag: str
    label: str
    origin: tuple[float, float, float]
    view: tuple[float, float, float, float, float]
    time: int
    setup: tuple[str, ...] = ()
    java_setup: tuple[str, ...] = ()  # run by the Java half alone, after `setup`
    weather: str = "clear"
    settle: int = 100
    fov: int = 70
    notes: str = ""
    java: tuple[str, ...] = field(default=JAVA_VIBRANT)
    addon: str = ""  # a folder of `pair_addons.py` both halves install; empty for a game with no add-on
    # Where Bedrock's clouds stood in the pair's Bedrock picture, as Java game ticks past a whole cloud
    # round (`CLOUD_ROUND`): Bedrock drifts its clouds by the client ticks since the world opened
    # (FINDINGS-RE 83). A clock `bedrock_pair.py shoot` recorded beside the picture takes its place.
    cloud_clock: int = 0

    @property
    def name(self) -> str:
        return f"{self.tag}-{self.label}"

    def place(self, text: str) -> str:
        """The text with each `${x+n}` placeholder written as the origin's coordinate plus n."""
        def value(match: re.Match) -> str:
            number = self.origin["xyz".index(match.group(1))] + float(match.group(2) or 0)
            return str(int(number)) if number == int(number) else str(number)
        return OFFSET.sub(value, text)

    def camera(self) -> str:
        return " ".join(str(part) for part in self.view)

    def bedrock_commands(self) -> list[str]:
        """The commands that build the scene in Bedrock and stand the player where the Java camera
        stands, each fill cut to Bedrock's limit."""
        return ([part for command in self.setup for part in split_fill(bedrock_spelling(self.place(command)))]
                + [f"tp @s {self.camera()}", f"time set {self.time}", f"weather {self.weather}",
                   "kill @e[type=!player]"])


# Block states the scenes write in Java's spelling, with Bedrock's. Bedrock refuses a function file
# whole when one of its lines does not parse.
BEDROCK_STATES = {"[persistent=true]": '["persistent_bit"=true]', "[lit=true]": '["lit"=true]',
                  "glow_lichen[down=true]": 'glow_lichen["multi_face_direction_bits"=1]'}


def bedrock_spelling(command: str) -> str:
    for java, bedrock in BEDROCK_STATES.items():
        command = command.replace(java, bedrock)
    return command


# Bedrock refuses a fill of more blocks than this.
FILL_LIMIT = 32768


def split_fill(command: str) -> list[str]:
    """A `fill` between two absolute corners, cut in halves along its longest side until each part
    holds no more than `FILL_LIMIT` blocks; any other command as it is."""
    words = command.split()
    if words[0] != "fill" or len(words) < 8:
        return [command]
    try:
        corners = [int(float(word)) for word in words[1:7]]
    except ValueError:
        return [command]
    low = [min(corners[i], corners[i + 3]) for i in range(3)]
    high = [max(corners[i], corners[i + 3]) for i in range(3)]
    sides = [high[i] - low[i] + 1 for i in range(3)]
    if sides[0] * sides[1] * sides[2] <= FILL_LIMIT:
        return [command]
    axis = sides.index(max(sides))
    middle = low[axis] + sides[axis] // 2
    first_high, second_low = list(high), list(low)
    first_high[axis], second_low[axis] = middle - 1, middle
    rest = " ".join(words[7:])
    return [part for corner_low, corner_high in ((low, first_high), (second_low, high))
            for part in split_fill(" ".join(["fill", *map(str, corner_low), *map(str, corner_high), rest]))]


def box(x1, y1, z1, x2, y2, z2, block):
    return scenes.box(x1, y1, z1, x2, y2, z2, block)


at = scenes.at

# Two white pillars 20 blocks apart and 20 blocks ahead, high over the land: their spacing on the
# picture gives each edition's field of view.
fov_pillars = [f"fill {at(-10, -6, -20)} {at(-10, 10, -20)} minecraft:white_concrete",
               f"fill {at(10, -6, -20)} {at(10, 10, -20)} minecraft:white_concrete",
               f"fill {at(-10, 1, -20)} {at(10, 1, -20)} minecraft:red_concrete"]

aquarium = box(-9, -1, -9, 9, 7, 9, "minecraft:stone_bricks") + box(-8, 0, -8, 8, 7, 8, "minecraft:air") + \
    box(-8, 0, -8, 8, 0, 8, "minecraft:sand") + [
        f"fill {at(-6, 1, -6)} {at(-6, 2, -6)} minecraft:red_concrete",
        f"fill {at(-2, 1, -6)} {at(-2, 3, -6)} minecraft:orange_concrete",
        f"fill {at(2, 1, -6)} {at(2, 4, -6)} minecraft:yellow_concrete",
        f"fill {at(6, 1, -6)} {at(6, 2, -6)} minecraft:lime_concrete",
        f"fill {at(3, 1, 0)} {at(3, 2, 0)} minecraft:white_concrete",
        f"fill {at(-8, 7, -8)} {at(8, 7, 8)} minecraft:air",
    ] + box(-8, 1, -8, 8, 6, 8, "minecraft:water replace minecraft:air")

# The cave of scene 09 with what both editions spell alike: no vines, no lichen and no biome fill.
cave = box(-14, -26, -14, 14, -10, 14, "minecraft:stone") + box(-12, -24, -12, 12, -12, 12, "minecraft:air") + [
    f"fill {at(-12, -24, -12)} {at(12, -24, 12)} minecraft:moss_block",
    f"fill {at(-12, -24, -12)} {at(-7, -19, 12)} minecraft:stone",
    f"fill {at(8, -24, -12)} {at(12, -18, 12)} minecraft:stone",
    f"fill {at(-6, -23, -3)} {at(-4, -22, 1)} minecraft:clay",
    f"fill {at(4, -11, -6)} {at(7, 1, -3)} minecraft:air",
    f"setblock {at(-1, -23, -4)} minecraft:azalea",
    f"setblock {at(2, -23, -8)} minecraft:flowering_azalea",
    f"fill {at(-3, -24, -10)} {at(-1, -24, -8)} minecraft:water",
]

# A stone room high in the air, closed on every side: no sky light and no block light reach it.
sealed = box(-6, -1, -6, 6, 6, 6, "minecraft:stone") + box(-5, 0, -5, 5, 5, 5, "minecraft:air") + [
    f"fill {at(-2, 0, -5)} {at(2, 2, -5)} minecraft:white_concrete",
    f"fill {at(3, 0, -4)} {at(4, 1, -3)} minecraft:cobblestone",
]

# A floor high in the air, with room above it. Bedrock has no `fillbiome`, so only the Java half paints
# plains under it (`Pair.java_setup`).
platform = box(-12, -1, -12, 12, -1, 12, "minecraft:polished_andesite") + box(-12, 0, -12, 12, 12, 12, "minecraft:air")
plains_under_platform = tuple(command.replace("fill ", "fillbiome ", 1)
                              for command in box(-16, -8, -16, 16, 16, 16, "minecraft:plains"))
materials = ["copper_block", "exposed_copper", "weathered_copper", "oxidized_copper", "gold_block", "iron_block",
             "diamond_block", "emerald_block", "amethyst_block", "glowstone", "sea_lantern", "shroomlight"]
material_row = platform + [f"fill {at(-11 + 2 * i, 0, -6)} {at(-11 + 2 * i, 1, -6)} minecraft:{block}"
                           for i, block in enumerate(materials)] + [
    f"fill {at(-6, 0, 2)} {at(-6, 4, 2)} minecraft:oak_log", f"fill {at(6, 0, 2)} {at(6, 4, 2)} minecraft:oak_log",
    f"fill {at(-8, 5, 0)} {at(8, 5, 4)} minecraft:oak_leaves[persistent=true]"]
mirror = platform + box(-12, -2, -12, 12, -2, 12, "minecraft:polished_andesite") + [
    f"fill {at(-10, -1, -10)} {at(10, -1, 0)} minecraft:water",
    f"fill {at(-10, -1, 1)} {at(10, -1, 10)} minecraft:polished_blackstone",
    f"fill {at(-10, 0, -11)} {at(10, 6, -11)} minecraft:red_concrete",
    f"fill {at(-4, 0, -11)} {at(4, 6, -11)} minecraft:white_concrete"]
lights = platform + [f"setblock {at(-8 + 4 * i, 0, -4)} minecraft:{block}"
                     for i, block in enumerate(["torch", "lantern", "soul_lantern", "soul_torch", "end_rod"])] + [
    f"fill {at(-10, 0, -8)} {at(10, 4, -8)} minecraft:white_concrete"]
open_ground = box(-24, -1, -56, 24, -1, 8, "minecraft:grass_block") + box(-24, 0, -56, 24, 16, 8, "minecraft:air")
snowy = open_ground + [f"fill {at(-6, 0, -10)} {at(-6, 4, -10)} minecraft:spruce_log",
                       f"fill {at(-8, 4, -12)} {at(-4, 6, -8)} minecraft:spruce_leaves[persistent=true]",
                       f"fill {at(6, 0, -16)} {at(6, 4, -16)} minecraft:spruce_log",
                       f"fill {at(4, 4, -18)} {at(8, 6, -14)} minecraft:spruce_leaves[persistent=true]"]
west_pillars = [f"fill {at(-4 - 8 * i, 0, -3 + 5 * (i % 3))} {at(-4 - 8 * i, 10, -3 + 5 * (i % 3))} "
                "minecraft:white_concrete" for i in range(6)]
pale = box(-56, -1, -16, 16, -1, 16, "minecraft:grass_block") + box(-56, 0, -16, 16, 16, 16, "minecraft:air") + \
    west_pillars
dusty = box(-56, -1, -16, 16, -1, 16, "minecraft:smooth_sandstone") + box(-56, 0, -16, 16, 16, 16, "minecraft:air") + \
    west_pillars

PAIRS = [
    Pair("00", "fov", (0, 200, 0), (0.5, 200, 0.5, 180, 0), 6000, tuple(fov_pillars),
         cloud_clock=5850,
         notes="Calibration: the pillars stand 20 blocks either side of the view, 20 ahead."),
    Pair("02", "sky-noon", (-384, 142, 800), (-384, 157, 800, 0, -12), 6000,
         cloud_clock=8675,
         notes="Cherry grove at noon, the sky above the hills."),
    Pair("03", "sky-sunset", (-2432, 78, 864), (-2432, 83, 864, 90, -3), 11700,
         cloud_clock=1775,
         notes="Desert, looking west into the setting sun."),
    Pair("04", "forest-fog", (384, 111, -448), (384, 121, -448, 30, 5), 2500,
         notes="Old growth pine taiga in the morning, Mojang's own fog over it."),
    Pair("04b", "forest-fog-high", (384, 111, -448), (384, 150, -448, 30, 8), 2500,
         (f"fill {at(-4, 35, -4)} {at(4, 47, 4)} minecraft:air",),
         cloud_clock=3100,
         notes="Scene 04 from 39 blocks over the ground, above the tallest pines, in air cleared round the camera: "
               "each edition places its own trees, and a pine standing at the camera filled one half's frame."),
    Pair("05", "night", (796, 71, -1468), (796, 99, -1468, 180, 15), 18000,
         cloud_clock=11100,
         notes="Forest at midnight under the moon."),
    Pair("06", "water-inside", (7000, 120, 7000), (7000.5, 123.5, 7007.5, 180, 10), 4000, tuple(aquarium),
         notes="Inside a flooded box of stone bricks, coloured pillars at the far end."),
    Pair("06n", "water-inside-neutral", (0, 120, 0), (0.5, 122.5, 7.5, 180, -4), 4000, tuple(aquarium),
         notes="Scene 06 over the ocean at the world's middle, whose grade is Mojang's default (6500 K), so "
               "the cold grade of 06's windswept hills is out of the comparison. The camera looks a little up, so "
               "the lit surface is in the frame."),
    Pair("07", "water-above", (72, 63, -38), (72.5, 68, -37.5, 0, 50), 6000,
         cloud_clock=13625,
         notes="A shallow sea seen from five blocks up."),
    Pair("09", "cave-shaft", (17968, 64, 6224), (17968.5, 43.5, 6234.5, 180, -5), 5000, tuple(cave),
         notes="A cave lit through a shaft from the surface."),
    Pair("10", "sealed-room", (8000, 150, 8000), (8000.5, 150, 8004.5, 180, 10), 6000, tuple(sealed),
         notes="A closed stone room with no light at all."),
    Pair("11", "torch-room", (8000, 150, 8000), (8000.5, 150, 8004.5, 180, 10), 6000,
         tuple(sealed + [f"setblock {at(-3, 0, -3)} minecraft:torch"]),
         notes="The closed room of scene 10 lit by one torch on its floor."),
    Pair("12", "light-shaft", (-992, 124, 928), (-986.5, 102, 933.5, 180, -15), 6000,
         tuple(cave + box(2, 2, -8, 9, 45, -1, "minecraft:air")),
         notes="The cave of scene 09 dug under the pale garden, Mojang's densest air and dimmest sun (5 lux at noon), "
               "with the trees over its shaft cut away. The camera stands where the shaft's sky light reaches: "
               "Bedrock scatters no sunlight in the air while the camera has none."),
    Pair("13", "materials", (9000, 200, 9000), (9000.5, 200, 9001.5, 180, 8), 9500, tuple(material_row),
         java_setup=plains_under_platform,
         notes="Copper in four ages, gold, iron, diamond, emerald, amethyst and glowing blocks in a low sun, with a "
               "leaf roof casting shadows."),
    Pair("14", "reflections", (9100, 200, 9000), (9100.5, 200, 9003.5, 180, 4), 11000, tuple(mirror),
         java_setup=plains_under_platform,
         notes="A still pool and polished blackstone before a red and white wall, in a low sun."),
    Pair("15", "block-lights", (9200, 200, 9000), (9200.5, 201, 9003.5, 180, 15), 18000, tuple(lights),
         java_setup=plains_under_platform,
         notes="Torch, lantern, soul lantern, soul torch and end rod at midnight. Neither half draws point lights: "
               "Bedrock on PC draws none at any Block Light Quality, so Java stays at Standard."),
    Pair("16", "rain", (-384, 142, 800), (-384, 157, 800, 0, -12), 6000, weather="rain", cloud_clock=23875,
         notes="Scene 02 in rain: Bedrock turns the sun to nothing and greys the clouds."),
    Pair("17", "sunrise", (-2432, 78, 864), (-2432, 83, 864, -90, -3), 23300, cloud_clock=25325,
         notes="The desert of scene 03 at sunrise, looking east."),
    Pair("18", "snow", (864, 100, -1184), (864.5, 102, -1177.5, 180, 8), 6000, tuple(snowy), weather="rain",
         cloud_clock=64800,
         notes="Snowfall over a platform in the air above snowy plains, where rain falls as snow."),
    Pair("03f", "sky-sunset-forest", (796, 71, -1468), (796, 99, -1468, 90, -5), 11800,
         cloud_clock=2650,
         notes="Capture scene 03 A: the forest of scene 05 at 11800, looking west into the sunset."),
    Pair("20", "chamber", (7600, 120, 7000), (7600.5, 122.6, 7008.5, 180, 8), 6000, tuple(scenes.chamber),
         notes="Capture scenes 10 B and 13 B: a closed tuff and copper room lit only by five weathered copper bulbs "
               "(block light 8)."),
    Pair("21", "aquifer", (7200, 120, 7000), (7200.5, 121.5, 7008.5, 200, 15), 5000, tuple(scenes.aq),
         notes="Capture scenes 16 B and 36 B: under water in a flooded stone box lit through a shaft in its roof."),
    Pair("21s", "aquifer-shaft", (7200, 120, 7000), (7200.5, 121.5, 7008.5, 217, -10), 5000, tuple(scenes.aq),
         notes="Scene 21 looking down the flooded room towards the deepslate floor, as capture scene 36 B."),
    Pair("16a", "water-inside-capture", (7000, 120, 7000), (7000.5, 123.5, 7007.5, 180, 10), 4000, tuple(scenes.uw),
         notes="Capture scene 16 A as built: scene 06 with the blue concrete block on the floor. It pushes no fog, "
               "so both editions draw the biome's own water and fog."),
    Pair("16c", "water-inside-capture-parts", (7000, 120, 7000), (7000.5, 123.5, 7007.5, 180, 10), 4000,
         tuple(scenes.uw), java=("colour_grading", "water", "sun_shadows"),
         notes="Scene 16a with only the parts capture scene 16 A turns on in Java. Bedrock draws every part, so 16a "
               "compares like with like and 16c ties the pair to the capture."),
    Pair("19", "dense-fog", (-992, 160, 928), (-979.5, 161.5, 928.5, 90, 2), 11000, tuple(pale),
         cloud_clock=4450,
         notes="Pale garden fog, Mojang's densest air, over a platform above the pale garden: white pillars every 8 "
               "blocks fade into it, and the low western sun behind them casts their shadows through the fog."),
    Pair("22", "addon-fog", (-2432, 100, 864), (-2419.5, 101.5, 864.5, 90, 3), 6000, tuple(dusty), addon="fogpair",
         cloud_clock=1875,
         notes="The fog pair add-on's own desert fog (8 to 96 blocks, and a thin volumetric air) in clear weather "
               "at noon, over a platform above the desert of scene 03: white pillars every 8 blocks fade into it."),
]


def java_lines(pairs: list[Pair], clocks: dict[str, int] | None = None) -> list[str]:
    """The scene file `CaptureClientGameTest` reads, one picture per pair, named `<tag>-<label>.png`.
    `clocks` holds the cloud clocks recorded with the Bedrock pictures, by pair name."""
    lines = []
    for pair in pairs:
        clock = (clocks or {}).get(pair.name, pair.cloud_clock) % CLOUD_ROUND
        x, y, z = pair.origin
        lines += [f"scene {pair.tag} {pair.label}", f"anchor fixedy {x} {y} {z}"]
        lines += [f"setup {command}" for command in pair.setup + pair.java_setup]
        lines += [f"view {pair.camera()}", f"time {pair.time}", "toggle none", "also " + " ".join(pair.java),
                  f"weather {pair.weather}", "iris", f"render {RENDER}", f"settle {pair.settle}", f"fov {pair.fov}", "clouds fancy",
                  f"cloudclock {clock}", ""]
    return lines
