"""The builds of the Vibrant Visuals tour: one function per stage, written as Bedrock function lines.

Every line is a `fill` or a `setblock` at coordinates relative to the stage's origin, so a stage
can stand wherever the tour's script runs its function with `execute positioned`. The origin is the
first block of air over the stage's floor: a floor block is at a `y` of -1. North is minus `z`.

Only block names and states that both editions read are used, in Bedrock's spelling, and every
`fill` stays under Bedrock's limit of 32768 blocks.
"""

from __future__ import annotations

import math
import random
from dataclasses import dataclass, field

FILL_LIMIT = 32 * 32 * 32

Point = tuple[int, int, int]


def leaves(kind: str) -> str:
    return f'minecraft:{kind}_leaves ["persistent_bit"=true]'


def log(kind: str, axis: str = "y") -> str:
    return f'minecraft:{kind} ["pillar_axis"="{axis}"]'


AIR = "minecraft:air"
WATER = "minecraft:water"
LANTERN = 'minecraft:lantern ["hanging"=false]'
HANGING_LANTERN = 'minecraft:lantern ["hanging"=true]'
SOUL_LANTERN = 'minecraft:soul_lantern ["hanging"=false]'
HANGING_SOUL_LANTERN = 'minecraft:soul_lantern ["hanging"=true]'
TORCH = 'minecraft:torch ["torch_facing_direction"="top"]'
SOUL_TORCH = 'minecraft:soul_torch ["torch_facing_direction"="top"]'
END_ROD = 'minecraft:end_rod ["facing_direction"=1]'
CRYSTAL = "vvtour:glow_crystal"
FLOWERS = ("minecraft:poppy", "minecraft:dandelion", "minecraft:azure_bluet", "minecraft:oxeye_daisy",
           "minecraft:cornflower", "minecraft:allium")


def relative(value: int) -> str:
    return "~" if value == 0 else f"~{value}"


def place(point: Point) -> str:
    return " ".join(relative(value) for value in point)


@dataclass
class Stage:
    """The lines of one stage's function, and the corners of its build across: (west, north), (east, south)."""
    name: str
    corners: tuple[tuple[int, int], tuple[int, int]]
    lines: list[str] = field(default_factory=list)

    def fill(self, first: Point, second: Point, block: str, mode: str = "") -> Stage:
        """`fill` lines over the box, cut into pieces Bedrock accepts in one command."""
        low = tuple(min(a, b) for a, b in zip(first, second))
        high = tuple(max(a, b) for a, b in zip(first, second))
        for x in range(low[0], high[0] + 1, 32):
            for y in range(low[1], high[1] + 1, 32):
                for z in range(low[2], high[2] + 1, 32):
                    top = (min(x + 31, high[0]), min(y + 31, high[1]), min(z + 31, high[2]))
                    suffix = f" {mode}" if mode else ""
                    self.lines.append(f"fill {place((x, y, z))} {place(top)} {block}{suffix}")
        return self

    def put(self, point: Point, block: str) -> Stage:
        self.lines.append(f"setblock {place(point)} {block}")
        return self

    def clear(self, height: int, depth: int = 6) -> Stage:
        """Air over the whole stage, so nothing the land put there stands in a build."""
        (west, north), (east, south) = self.corners
        return self.fill((west, -depth, north), (east, height, south), AIR)

    def floor(self, top: str, under: str = "minecraft:stone", reach: int = 16) -> Stage:
        self.fill((-reach, -4, -reach), (reach, -2, reach), under)
        return self.fill((-reach, -1, -reach), (reach, -1, reach), top)

    def round_tree(self, base: Point, trunk: str, crown: str, height: int = 5, spread: int = 2) -> Stage:
        x, y, z = base
        self.fill((x - spread, y + height - 1, z - spread), (x + spread, y + height, z + spread), crown)
        self.fill((x - spread - 1, y + height - 1, z - spread + 1), (x + spread + 1, y + height, z + spread - 1), crown)
        self.fill((x - spread + 1, y + height - 1, z - spread - 1), (x + spread - 1, y + height, z + spread + 1), crown)
        self.fill((x - spread + 1, y + height + 1, z - spread + 1), (x + spread - 1, y + height + 2, z + spread - 1), crown)
        return self.fill((x, y, z), (x, y + height, z), trunk)

    def spruce(self, base: Point, height: int = 9) -> Stage:
        x, y, z = base
        crown = leaves("spruce")
        for layer, radius in ((2, 2), (3, 2), (4, 1), (5, 2), (6, 1), (7, 1), (8, 0)):
            if layer >= height:
                break
            self.fill((x - radius, y + layer, z - radius + (radius == 2)), (x + radius, y + layer, z + radius - (radius == 2)), crown)
            self.fill((x - radius + (radius == 2), y + layer, z - radius), (x + radius - (radius == 2), y + layer, z + radius), crown)
        self.put((x, y + height, z), crown)
        return self.fill((x, y, z), (x, y + height - 2, z), log("spruce_log"))

    def scatter(self, seed: str, count: int, area: tuple[Point, Point], blocks: tuple[str, ...],
                keep_out: tuple[tuple[Point, Point], ...] = ()) -> Stage:
        """Plants on random free spots of the area, the same spots on every build."""
        chooser = random.Random(seed)
        (x1, y, z1), (x2, _, z2) = area
        for _ in range(count):
            spot = (chooser.randint(x1, x2), y, chooser.randint(z1, z2))
            block = chooser.choice(blocks)
            if any(low[0] <= spot[0] <= high[0] and low[2] <= spot[2] <= high[2] for low, high in keep_out):
                continue
            self.put(spot, block)
        return self


def garden() -> Stage:
    """A garden with a slatted pergola over a pale stone floor, an oak, a cherry tree and a pond."""
    stage = Stage("garden", ((-28, -28), (28, 28))).clear(30)
    stage.fill((-28, -6, -28), (28, -2, 28), "minecraft:dirt")
    stage.fill((-28, -1, -28), (28, -1, 28), "minecraft:grass_block")
    stage.fill((-14, -1, -13), (6, -1, 0), "minecraft:smooth_stone")
    stage.fill((-1, -1, 1), (1, -1, 20), "minecraft:mossy_stone_bricks")
    for x in (-5, 5):
        for z in (-11, -2):
            stage.fill((x, 0, z), (x, 3, z), log("spruce_log"))
    for z in (-11, -2):
        stage.fill((-6, 4, z), (6, 4, z), log("stripped_spruce_log", "x"))
    for x in range(-6, 7, 2):
        stage.fill((x, 5, -12), (x, 5, -1), "minecraft:spruce_planks")
    stage.put((0, 4, -7), HANGING_LANTERN)
    stage.fill((-3, 0, -9), (3, 0, -9), "minecraft:spruce_planks")
    stage.fill((9, -1, -7), (13, -1, -3), WATER)
    stage.fill((9, -2, -7), (13, -2, -3), "minecraft:clay")
    stage.round_tree((-19, 0, -6), log("oak_log"), leaves("oak"), height=6, spread=3)
    stage.round_tree((13, 0, -17), log("cherry_log"), leaves("cherry"), height=5, spread=3)
    stage.fill((-24, 0, -24), (24, 1, -23), leaves("azalea"))
    stage.fill((-24, 0, -22), (-23, 1, 16), leaves("azalea"))
    beds = ((-14, -1, -13), (6, 6, 0)), ((8, -1, -8), (14, 6, -2)), ((-2, -1, 0), (2, 6, 22)), \
        ((-23, -1, -10), (-15, 6, -2)), ((9, -1, -21), (17, 6, -13)), ((4, -1, 4), (12, 6, 12))
    stage.scatter("garden flowers", 70, ((-21, 0, -21), (21, 0, 18)), FLOWERS, beds)
    stage.scatter("garden grass", 120, ((-22, 0, -22), (22, 0, 20)),
                  ("minecraft:short_grass", "minecraft:short_grass", "minecraft:fern"), beds)
    return stage


def overlook() -> Stage:
    """The top of a stone tower over the clouds, with a low parapet and a lantern on each corner."""
    stage = Stage("overlook", ((-10, -10), (10, 10))).clear(16, depth=4)
    stage.fill((-3, -60, -3), (3, -3, 3), "minecraft:stone_bricks")
    stage.fill((-5, -2, -5), (5, -2, 5), "minecraft:stone_bricks")
    stage.fill((-5, -1, -5), (5, -1, 5), "minecraft:polished_andesite")
    stage.fill((-5, 0, -5), (5, 0, 5), "minecraft:stone_brick_wall")
    stage.fill((-4, 0, -4), (4, 0, 4), AIR)
    for x in (-5, 5):
        for z in (-5, 5):
            stage.put((x, 1, z), LANTERN)
    return stage


def hall() -> Stage:
    """A ruined stone hall whose broken roof lets the sun fall through in beams."""
    stage = Stage("hall", ((-13, -13), (13, 13))).clear(16)
    stage.fill((-12, -3, -12), (12, -2, 12), "minecraft:stone")
    stage.fill((-12, -1, -12), (12, 12, 12), "minecraft:stone_bricks")
    stage.fill((-11, 0, -11), (11, 11, 11), AIR)
    chooser = random.Random("hall walls")
    for _ in range(90):
        side = chooser.choice(("x", "z"))
        along = chooser.randint(-12, 12)
        height = chooser.randint(0, 12)
        edge = chooser.choice((-12, 12))
        spot = (edge, height, along) if side == "x" else (along, height, edge)
        stage.put(spot, chooser.choice(("minecraft:mossy_stone_bricks", "minecraft:cracked_stone_bricks")))
    stage.fill((-11, -1, -11), (11, -1, 11), "minecraft:polished_andesite")
    stage.scatter("hall moss", 60, ((-11, -1, -11), (11, -1, 11)), ("minecraft:moss_block",))
    for x in (-6, 6):
        for z in (-6, 1):
            stage.fill((x, 0, z), (x + 1, 11, z + 1), "minecraft:polished_deepslate")
    for low, high in (((-4, 12, -8), (-2, 12, -5)), ((3, 12, -10), (5, 12, -8)), ((0, 12, -3), (3, 12, -1)),
                      ((-9, 12, 1), (-7, 12, 4)), ((-1, 12, 6), (1, 12, 9)), ((6, 12, 3), (8, 12, 4))):
        stage.fill(low, high, AIR)
    stage.fill((7, 9, -12), (11, 12, -12), AIR)
    stage.scatter("hall plants", 30, ((-10, 0, -10), (10, 0, 10)),
                  ("minecraft:fern", "minecraft:short_grass", "minecraft:moss_carpet"),
                  (((-7, 0, -7), (8, 0, 3)),))
    stage.put((-9, 0, -9), "minecraft:azalea")
    stage.put((9, 0, 4), "minecraft:flowering_azalea")
    return stage


def grove() -> Stage:
    """A lantern-lit path running east between rows of spruce, for the fog to close over."""
    stage = Stage("grove", ((-34, -16), (34, 16))).clear(18)
    stage.fill((-34, -4, -16), (34, -2, 16), "minecraft:dirt")
    stage.fill((-34, -1, -16), (34, -1, 16), "minecraft:podzol")
    stage.fill((-34, -1, -1), (34, -1, 1), "minecraft:coarse_dirt")
    for x in range(-24, 34, 8):
        for z in (-2, 2):
            stage.fill((x, 0, z), (x, 1, z), "minecraft:spruce_fence")
            stage.put((x, 2, z), LANTERN)
    chooser = random.Random("grove trees")
    for x in range(-32, 32, 6):
        for side in (-1, 1):
            stage.spruce((x + chooser.randint(0, 2), 0, side * chooser.randint(6, 11)), chooser.randint(8, 11))
    stage.scatter("grove ferns", 140, ((-33, 0, -15), (33, 0, 15)),
                  ("minecraft:fern", "minecraft:short_grass", "minecraft:short_grass"), (((-34, 0, -2), (34, 0, 2)),))
    return stage


def lagoon() -> Stage:
    """A clear lagoon over sand and sunken ruins, with an island, a pier and a lookout on the east."""
    stage = Stage("lagoon", ((-26, -26), (26, 26))).clear(16, depth=10)
    stage.fill((-26, -10, -26), (26, -8, 26), "minecraft:stone")
    stage.fill((-26, -7, -26), (26, -1, 26), "minecraft:smooth_sandstone")
    stage.fill((-22, -7, -22), (22, -7, 22), "minecraft:sand")
    stage.fill((-22, -6, -22), (22, -1, 22), WATER)
    stage.scatter("lagoon gravel", 50, ((-21, -7, -21), (21, -7, 21)), ("minecraft:gravel", "minecraft:clay"))
    chooser = random.Random("lagoon floor")
    for _ in range(14):
        x, z = chooser.randint(-20, 8), chooser.randint(-20, 20)
        stage.fill((x, -6, z), (x + chooser.randint(0, 1), -6, z + chooser.randint(0, 1)),
                   chooser.choice(("minecraft:brain_coral_block", "minecraft:tube_coral_block",
                                   "minecraft:horn_coral_block", "minecraft:fire_coral_block")))
    for x, z, height in ((-4, -6, 4), (-4, 2, 3), (2, -6, 2), (2, 2, 4)):
        stage.fill((x, -6, z), (x, -6 + height, z), "minecraft:chiseled_sandstone")
    stage.fill((-4, -2, -6), (-4, -2, 2), "minecraft:cut_sandstone")
    stage.fill((-3, -6, -3), (1, -6, -1), "minecraft:prismarine_bricks")
    stage.put((-1, -6, -2), "minecraft:sea_lantern")
    stage.put((10, -6, 9), "minecraft:sea_lantern")
    stage.fill((-17, -6, -9), (-11, -1, -3), "minecraft:sand")
    stage.fill((-16, 0, -8), (-12, 0, -4), "minecraft:sand")
    stage.fill((-15, 0, -7), (-13, 0, -5), "minecraft:grass_block")
    stage.fill((-14, 1, -6), (-14, 6, -6), log("jungle_log"))
    stage.fill((-17, 6, -6), (-11, 6, -6), leaves("jungle"))
    stage.fill((-14, 6, -9), (-14, 6, -3), leaves("jungle"))
    stage.fill((-15, 7, -7), (-13, 7, -5), leaves("jungle"))
    stage.fill((12, -1, -2), (23, -1, 2), "minecraft:oak_planks")
    for z in (-2, 2):
        for x in (12, 16, 20):
            stage.fill((x, -7, z), (x, -2, z), log("oak_log"))
        for x in (16, 20):
            stage.fill((x, 0, z), (x, 6, z), log("oak_log"))
    stage.fill((15, 7, -3), (21, 7, 3), "minecraft:oak_planks")
    stage.fill((22, 0, -1), (22, 6, 1), "minecraft:oak_planks")
    return stage


def courtyard() -> Stage:
    """A colonnade round a reflecting pool on a floor of polished mirror stone, before a red wall."""
    stage = Stage("courtyard", ((-18, -18), (18, 18))).clear(16)
    stage.floor("vvtour:mirror_stone", reach=16)
    stage.fill((-2, -2, -14), (2, -2, 4), "minecraft:dark_prismarine")
    stage.fill((-2, -1, -14), (2, -1, 4), WATER)
    for x in (-7, 7):
        for z in range(-14, 8, 4):
            stage.fill((x, 0, z), (x, 6, z), 'minecraft:quartz_pillar ["pillar_axis"="y"]')
        stage.fill((x, 7, -15), (x, 7, 7), "minecraft:smooth_quartz")
    stage.fill((-14, 0, -17), (14, 9, -17), "minecraft:red_concrete")
    stage.fill((-3, 0, -17), (3, 9, -17), "minecraft:white_concrete")
    stage.fill((-3, 10, -17), (3, 10, -17), "minecraft:gold_block")
    for x in (-11, 11):
        stage.fill((x, 0, -16), (x, 4, -16), "minecraft:white_concrete")
        stage.put((x, 5, -16), LANTERN)
    return stage


def gallery() -> Stage:
    """The tour's own materials on plinths in an arc, and vanilla's metals and gems on a shelf behind."""
    stage = Stage("gallery", ((-16, -16), (16, 16))).clear(14)
    stage.floor("minecraft:polished_blackstone", reach=16)
    own = ("vvtour:carved_stone", "vvtour:patina_tiles", "vvtour:polished_brass", "vvtour:glow_crystal",
           "vvtour:brushed_steel", "vvtour:glazed_tile", "vvtour:mirror_stone")
    for index, block in enumerate(own):
        angle = math.radians(-66 + 22 * index)
        x, z = round(9 * math.sin(angle)), round(3 - 9 * math.cos(angle))
        stage.put((x, 0, z), "minecraft:polished_blackstone_bricks")
        stage.put((x, 1, z), block)
    vanilla = ("minecraft:copper_block", "minecraft:exposed_copper", "minecraft:weathered_copper",
               "minecraft:oxidized_copper", "minecraft:gold_block", "minecraft:iron_block",
               "minecraft:diamond_block", "minecraft:emerald_block", "minecraft:amethyst_block")
    stage.fill((-10, 0, -10), (10, 1, -10), "minecraft:polished_blackstone_bricks")
    for index, block in enumerate(vanilla):
        stage.put((-8 + 2 * index, 2, -10), block)
    stage.fill((-12, 0, -12), (12, 4, -12), "minecraft:calcite")
    return stage


def street() -> Stage:
    """A narrow street at night, lit by lanterns, torches, soul fire, end rods and crystal."""
    stage = Stage("street", ((-20, -20), (20, 20))).clear(14)
    stage.floor("minecraft:cobblestone", reach=18)
    stage.fill((-4, -1, -18), (-3, -1, 14), "minecraft:stone_bricks")
    stage.fill((3, -1, -18), (4, -1, 14), "minecraft:stone_bricks")
    for side in (-1, 1):
        wall = 5 * side
        stage.fill((wall, 0, -18), (wall + 3 * side, 6, 14), "minecraft:spruce_planks")
        for z in range(-18, 15, 5):
            stage.fill((wall, 0, z), (wall, 6, z), log("dark_oak_log"))
        stage.fill((wall - side, 6, -18), (wall - side, 6, 14), "minecraft:dark_oak_planks")
        for z in range(-16, 14, 5):
            stage.fill((wall, 2, z), (wall, 3, z + 1), "minecraft:glass")
            stage.put((wall - side, 5, z + 1), HANGING_LANTERN)
    for z in (-12, 0, 10):
        for x in (-3, 3):
            stage.fill((x, 0, z), (x, 1, z), "minecraft:dark_oak_fence")
            stage.put((x, 2, z), TORCH)
    stage.fill((-1, -1, -7), (1, -1, -5), "minecraft:stone_bricks")
    stage.put((0, 0, -6), "minecraft:campfire")
    for x in (-2, 2):
        stage.put((x, 0, -6), CRYSTAL)
    stage.fill((-2, 0, -16), (2, 0, -15), "minecraft:polished_blackstone_bricks")
    stage.put((-2, 1, -16), SOUL_LANTERN)
    stage.put((2, 1, -16), SOUL_LANTERN)
    stage.put((-1, 1, -15), SOUL_TORCH)
    stage.put((1, 1, -15), SOUL_TORCH)
    stage.put((0, 1, -16), END_ROD)
    stage.put((0, 2, -16), END_ROD)
    stage.fill((-4, 0, -19), (4, 8, -19), "minecraft:stone_bricks")
    return stage


def tunnel() -> Stage:
    """A dark tunnel through the rock to a bright meadow, for the eye to adjust to."""
    stage = Stage("tunnel", ((-24, -52), (24, 8))).clear(16, depth=4)
    stage.fill((-7, -3, -26), (7, 9, 6), "minecraft:stone")
    chooser = random.Random("tunnel rock")
    for _ in range(70):
        x, y, z = chooser.randint(-7, 7), chooser.randint(-1, 9), chooser.randint(-26, 6)
        stage.fill((x, y, z), (x + 1, y + 1, z + 1),
                   chooser.choice(("minecraft:tuff", "minecraft:andesite", "minecraft:cobbled_deepslate",
                                   "minecraft:iron_ore", "minecraft:copper_ore", "minecraft:gravel")))
    stage.fill((-2, 0, -26), (2, 4, 3), AIR)
    stage.fill((-1, 5, -26), (1, 5, 3), AIR)
    stage.fill((-3, 0, -26), (3, 5, -24), AIR)
    stage.fill((-2, -1, -26), (2, -1, 3), "minecraft:gravel")
    stage.fill((-24, -4, -52), (24, -2, -27), "minecraft:dirt")
    stage.fill((-24, -1, -52), (24, -1, -27), "minecraft:grass_block")
    stage.round_tree((-6, 0, -38), log("birch_log"), leaves("birch"), height=6, spread=2)
    stage.round_tree((7, 0, -44), log("oak_log"), leaves("oak"), height=5, spread=3)
    stage.scatter("meadow flowers", 80, ((-22, 0, -50), (22, 0, -28)), FLOWERS + ("minecraft:short_grass",),
                  (((-9, 0, -41), (-3, 0, -35)), ((3, 0, -48), (11, 0, -40))))
    return stage


def terrace() -> Stage:
    """A covered terrace over a garden bed, for watching the rain or the snow come down."""
    stage = Stage("terrace", ((-16, -16), (16, 16))).clear(14)
    stage.floor("minecraft:stone_bricks", reach=14)
    stage.fill((-12, -1, -12), (12, -1, 0), "minecraft:grass_block")
    stage.fill((-3, -1, -9), (3, -1, -5), WATER)
    stage.fill((-3, -2, -9), (3, -2, -5), "minecraft:clay")
    for x in (-5, 5):
        for z in (2, 10):
            stage.fill((x, 0, z), (x, 4, z), log("dark_oak_log"))
    stage.fill((-6, 5, 1), (6, 5, 11), "minecraft:dark_oak_planks")
    stage.put((0, 4, 6), HANGING_LANTERN)
    stage.put((-4, 0, 9), "minecraft:barrel")
    stage.spruce((-9, 0, -10), 9)
    stage.spruce((9, 0, -8), 10)
    stage.round_tree((-10, 0, 4), log("oak_log"), leaves("oak"), height=5, spread=2)
    stage.scatter("terrace plants", 50, ((-11, 0, -11), (11, 0, -1)),
                  FLOWERS + ("minecraft:fern", "minecraft:short_grass"),
                  (((-4, 0, -10), (4, 0, -4)), ((-11, 0, -12), (-7, 0, -8)), ((7, 0, -10), (11, 0, -6))))
    return stage


STAGES = {stage.name: stage for stage in (garden(), overlook(), hall(), grove(), lagoon(), courtyard(), gallery(),
                                          street(), tunnel(), terrace())}
