"""The scenes `bedrock_pair.py` photographs in Bedrock and in Java, from one world seed.

Since 1.18 both editions shape the land from a seed the same way, so a place given by its
coordinates shows the same hills, shores and caves in both. Trees, grass and ores are placed apart
in each edition and differ. Every scene therefore stands at fixed coordinates, with the camera
given as the feet of a spectator (the eyes are 1.62 blocks higher in both editions), and builds what
it needs with commands both editions read the same way: plain block names, `fill` and `setblock`.

The Java half is written as the scene file `CaptureClientGameTest` reads (`java_lines`), and the
Bedrock half as the chat commands `bedrock_pair.py` types (`Pair.bedrock_commands`).
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field

import scenes

SEED = "12345"

# The Bedrock graphics settings every pair is taken with: Vibrant Visuals (`graphics_mode` 2) at the
# qualities the owner's install runs, written into Bedrock's `options.txt` for the run. Reflections 3
# is the High preset (1 Low, 2 Medium, 3 High, 4 Ultra).
BEDROCK_VIBRANT = {"graphics_mode": "2", "shadow_quality": "3", "cloud_quality": "3", "block_light_quality": "0",
                   "volumetric_fog_quality": "2", "reflections_quality": "3", "bloom_strength": "1"}

# What Bedbug draws in each Java picture: the Bedbug Vibrant shader pack with every Vibrant Visuals part
# on and the reflections Bedrock's half takes (High), at Java's default gamma of 0.5. Ray traced
# reflections are Bedbug's own and have no Bedrock counterpart to compare with.
JAVA_VIBRANT = ("colour_grading", "sky_scattering", "volumetric_fog", "water", "pbr", "sun_shadows", "point_lights",
                "reflections:high")

# Both editions draw the same render distance, which decides where the fog closes the view.
RENDER = 16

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
    weather: str = "clear"
    settle: int = 100
    fov: int = 70
    notes: str = ""
    java: tuple[str, ...] = field(default=JAVA_VIBRANT)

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
        """The chat commands that stand the Bedrock player where the Java camera stands."""
        return ([self.place(command) for command in self.setup]
                + [f"tp @s {self.camera()}", f"time set {self.time}", f"weather {self.weather}",
                   "kill @e[type=!player]"])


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

PAIRS = [
    Pair("00", "fov", (0, 200, 0), (0.5, 200, 0.5, 180, 0), 6000, tuple(fov_pillars),
         notes="Calibration: the pillars stand 20 blocks either side of the view, 20 ahead."),
    Pair("02", "sky-noon", (-384, 142, 800), (-384, 157, 800, 0, -12), 6000,
         notes="Cherry grove at noon, the sky above the hills."),
    Pair("03", "sky-sunset", (-2432, 78, 864), (-2432, 83, 864, 90, -3), 11700,
         notes="Desert, looking west into the setting sun."),
    Pair("04", "forest-fog", (384, 111, -448), (384, 121, -448, 30, 5), 2500,
         notes="Old growth pine taiga in the morning, Mojang's own fog over it."),
    Pair("04b", "forest-fog-high", (384, 111, -448), (384, 136, -448, 30, 8), 2500,
         notes="Scene 04 from over the canopy, where the trees of the two editions block less."),
    Pair("05", "night", (796, 71, -1468), (796, 99, -1468, 180, 15), 18000,
         notes="Forest at midnight under the moon."),
    Pair("06", "water-inside", (7000, 120, 7000), (7000.5, 123.5, 7007.5, 180, 10), 4000, tuple(aquarium),
         notes="Inside a flooded box of stone bricks, coloured pillars at the far end."),
    Pair("06n", "water-inside-neutral", (0, 120, 0), (0.5, 123.5, 7.5, 180, 10), 4000, tuple(aquarium),
         notes="Scene 06 over the ocean at the world's middle, whose grade is Mojang's default (6500 K), so "
               "the cold grade of 06's windswept hills is out of the comparison."),
    Pair("07", "water-above", (72, 63, -38), (72.5, 68, -37.5, 0, 50), 6000,
         notes="A shallow sea seen from five blocks up."),
    Pair("09", "cave-shaft", (17968, 64, 6224), (17968.5, 43.5, 6234.5, 180, -5), 5000, tuple(cave),
         notes="A cave lit through a shaft from the surface."),
    Pair("10", "sealed-room", (8000, 150, 8000), (8000.5, 150, 8004.5, 180, 10), 6000, tuple(sealed),
         notes="A closed stone room with no light at all."),
    Pair("11", "torch-room", (8000, 150, 8000), (8000.5, 150, 8004.5, 180, 10), 6000,
         tuple(sealed + [f"setblock {at(-3, 0, -3)} minecraft:torch"]),
         notes="The closed room of scene 10 lit by one torch on its floor."),
]


def java_lines(pairs: list[Pair]) -> list[str]:
    """The scene file `CaptureClientGameTest` reads, one picture per pair, named `<tag>-<label>.png`."""
    lines = []
    for pair in pairs:
        x, y, z = pair.origin
        lines += [f"scene {pair.tag} {pair.label}", f"anchor fixedy {x} {y} {z}"]
        lines += [f"setup {command}" for command in pair.setup]
        lines += [f"view {pair.camera()}", f"time {pair.time}", "toggle none", "also " + " ".join(pair.java),
                  f"weather {pair.weather}", "iris", f"render {RENDER}", f"settle {pair.settle}", f"fov {pair.fov}", "clouds fancy", ""]
    return lines
