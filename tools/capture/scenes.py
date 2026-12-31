"""The scenes `capture.py` photographs, written as the file `CaptureClientGameTest` reads.

Each scene is a block of lines:

    scene <tag> <label>     the pictures are named <tag>-<label>-<off|on>.png
    anchor <spec>           `fixed x z` (y is the surface), `fixedy x y z`, `shallow` (a sea three
                            blocks deep) or `biome <id> [x z [reach]]` (the nearest, from x z, with
                            the most of that biome within reach blocks)
    setup <command>         run in order; `!reload` rebuilds the chunks, `!wait <ticks>` waits
    view <x y z yaw pitch>  where the camera stands, ${x+n} being the anchor's x plus n
    time <ticks>            the clock while the pictures are taken
    toggle <option>         the option shot off and on, `reflections` for its three modes, `debug`
                            for one picture and one more per lighting term VibrantDebug draws (a scene
                            Bedbug Vibrant lights with Bedrock's light; any other fails), or
                            `none` for one picture
    also <options>          options on in both pictures; `reflections:<mode>` picks a reflections mode,
                            `block_light:<quality>` a Block Light Quality and `volumetric_fog:<quality>`
                            the Volumetric Fog Quality of a fog that is on
    weather <kind>          `clear` (the default), `rain` or `thunder`
    push <fog>              a fog pushed onto the player's stack
    iris                    drawn by the Bedbug Vibrant shader pack
    fabulous                Fabulous graphics
    render, settle, fov     render distance, ticks to settle, field of view
    clouds <status>         `off` (the default), `fast` or `fancy`
    cloudclock <ticks>      game ticks past a whole round of the clouds while the pictures are taken,
                            under 204800 (0 by default), which stands the clouds where they stood in a
                            Bedrock picture

Every option name is a `VibrantVisuals` constant in lower case. Colour grading is on in every scene
that does not toggle it, because a release is judged with it on. Scene B of a feature is framed to
match the Bedrock picture `capture.py` names for that feature; scene A is a general view.
"""

from __future__ import annotations

out: list[str] = []


def scene(name, anchor, view, time, toggle, setup=(), also=(), push=None, iris=False, fabulous=False,
          render=12, settle=100, fov=70):
    also = list(also)
    out.append(f"scene {name}")
    out.append(f"anchor {anchor}")
    for command in setup:
        out.append(f"setup {command}")
    out.append(f"view {view}")
    out.append(f"time {time}")
    out.append(f"toggle {toggle}")
    if toggle != "colour_grading" and "colour_grading" not in also:
        also.append("colour_grading")
    if also:
        out.append("also " + " ".join(also))
    if push:
        out.append(f"push {push}")
    if iris:
        out.append("iris")
    if fabulous:
        out.append("fabulous")
    out.append(f"render {render}")
    out.append(f"settle {settle}")
    out.append(f"fov {fov}")
    out.append("")


def offset(axis, delta):
    return "${%s%+g}" % (axis, delta) if delta else "${%s}" % axis


def box(x1, y1, z1, x2, y2, z2, block):
    """`fill` commands over the box, cut into pieces under the game's block limit."""
    commands = []
    for x_low in range(x1, x2 + 1, 16):
        x_high = min(x_low + 15, x2)
        for z_low in range(z1, z2 + 1, 16):
            z_high = min(z_low + 15, z2)
            for y_low in range(y1, y2 + 1, 64):
                y_high = min(y_low + 63, y2)
                commands.append(f"fill {at(x_low, y_low, z_low)} {at(x_high, y_high, z_high)} {block}")
    return commands


def pad(radius=20, height=30, top="minecraft:grass_block", biome=None):
    """A flat square of `top` over dirt with `height` blocks of air over it."""
    commands = box(-radius, -4, -radius, radius, -1, radius, "minecraft:dirt")
    commands += box(-radius, 0, -radius, radius, 0, radius, top)
    commands += box(-radius, 1, -radius, radius, height, radius, "minecraft:air")
    if biome:
        commands.append(f"fillbiome {at(-radius, -10, -radius)} {at(radius, height, radius)} {biome}")
    return commands


def at(dx, dy, dz):
    return f"{offset('x', dx)} {offset('y', dy)} {offset('z', dz)}"


FOREST = "biome minecraft:forest 1500 -1500 40"
# Built sets stand on plains far apart, so no set's blocks reach another's picture; the underground
# and floating ones stand in the air at fixed places.
PLAINS = {name: f"biome minecraft:plains {-9000 + 3000 * index} 6000 24" for index, name in enumerate(
    ["beach", "pbr", "pbr2", "pool", "trees", "copper", "sandpool", "mirror", "reflect", "cave"])}
AIR = {name: f"fixedy {7000 + 200 * index} 120 7000" for index, name in enumerate(["uwpool", "aquifer", "cave", "chamber"])}

# 01 colour grading
scene("01 colour-grading A", FOREST, f"{at(0, 28, 0)} 180 15", 3000, "colour_grading")
scene("01 colour-grading B", "biome minecraft:ice_spikes 0 0 40", f"{at(0, 3, 0)} 90 -6", 11300, "colour_grading", render=16)
# 02 sky noon
scene("02 sky-noon A", FOREST, f"{at(0, 28, 0)} 0 -8", 6000, "sky_scattering")
scene("02 sky-noon B", "biome minecraft:cherry_grove 0 0 30", f"{at(0, 15, 0)} 0 -12", 6000, "sky_scattering", render=16)
# 03 sky sunset
scene("03 sky-sunset A", FOREST, f"{at(0, 28, 0)} 90 -5", 11800, "sky_scattering")
scene("03 sky-sunset B", "biome minecraft:desert 0 0 48", f"{at(0, 5, 0)} 90 -3", 11700, "sky_scattering", render=16)
# 04 volumetric fog
scene("04 volumetric-fog A", FOREST, f"{at(0, 28, 0)} 180 10", 1500, "volumetric_fog", push="tp:haze", render=16)
scene("04 volumetric-fog B", "biome minecraft:old_growth_pine_taiga 0 0 30", f"{at(0, 10, 0)} 30 5", 2500,
      "volumetric_fog", render=16)

# 05 PBR entities
pbr_a = pad(12, 12) + [
    f"summon tp:burnish {at(-0.2, 1, 3)} {{NoAI:1b,Rotation:[160f,0f]}}",
    f"summon tp:prism {at(1.2, 1, 3)} {{NoAI:1b,Rotation:[200f,0f]}}",
]
scene("05 pbr-entities A", PLAINS["pbr"], f"{at(0.5, 0.3, 1.0)} 0 14", 2000, "pbr", pbr_a, fov=40)
path = pad(20, 20, biome="minecraft:taiga") + box(-16, 0, -1, 16, 0, 1, "minecraft:dirt_path") + [
    f"fill {at(-14, 1, -8)} {at(-8, 6, -4)} minecraft:spruce_planks",
    f"fill {at(-13, 1, -7)} {at(-9, 5, -5)} minecraft:air",
    f"fill {at(-15, 1, -9)} {at(-15, 6, -9)} minecraft:spruce_log",
    f"fill {at(-7, 1, -9)} {at(-7, 6, -9)} minecraft:spruce_log",
    f"fill {at(-15, 7, -9)} {at(-7, 7, -3)} minecraft:spruce_planks",
    f"setblock {at(-4, 1, -3)} minecraft:campfire",
    f"place feature minecraft:spruce {at(-12, 1, 6)}",
    f"place feature minecraft:spruce {at(-18, 1, -2)}",
    f"place feature minecraft:spruce {at(-6, 1, 9)}",
    f"setblock {at(-10, 1, 3)} minecraft:barrel",
    f"summon tp:burnish {at(0.63, 1, 1.81)} {{NoAI:1b,Rotation:[-60f,0f]}}",
    f"summon tp:prism {at(-0.59, 1, 0.77)} {{NoAI:1b,Rotation:[-80f,0f]}}",
    f"summon tp:burnish {at(-1.32, 1, 3.16)} {{NoAI:1b,Rotation:[-100f,0f]}}",
    f"summon tp:prism {at(-3.31, 1, 2.07)} {{NoAI:1b,Rotation:[-90f,0f]}}",
]
scene("05 pbr-entities B", PLAINS["pbr2"], f"{at(2.5, 1.3, 0.5)} 70 12", 11300, "pbr", path, fov=50)

# Water inside, which only the Bedbug Vibrant pack draws
uw = box(-9, -1, -9, 9, 7, 9, "minecraft:stone_bricks") + box(-8, 0, -8, 8, 7, 8, "minecraft:air") + \
    box(-8, 0, -8, 8, 0, 8, "minecraft:sand") + [
        f"fill {at(-6, 1, -6)} {at(-6, 2, -6)} minecraft:red_concrete",
        f"fill {at(-2, 1, -6)} {at(-2, 3, -6)} minecraft:orange_concrete",
        f"fill {at(2, 1, -6)} {at(2, 4, -6)} minecraft:yellow_concrete",
        f"fill {at(6, 1, -6)} {at(6, 2, -6)} minecraft:lime_concrete",
        f"fill {at(-4, 1, -2)} {at(-4, 1, -2)} minecraft:blue_concrete",
        f"fill {at(3, 1, 0)} {at(3, 2, 0)} minecraft:white_concrete",
        f"fill {at(-8, 7, -8)} {at(8, 7, 8)} minecraft:air",
    ] + box(-8, 1, -8, 8, 6, 8, "minecraft:water replace minecraft:air")
aq = box(-12, -6, -12, 12, 10, 12, "minecraft:stone") + box(-10, -4, -10, 10, 8, 10, "minecraft:air") + [
    f"fill {at(-10, -4, -10)} {at(10, -4, 10)} minecraft:deepslate",
    f"fill {at(-10, -3, -10)} {at(-4, 3, -4)} minecraft:stone",
    f"fill {at(4, -3, -10)} {at(10, 6, -6)} minecraft:stone",
    f"fill {at(-10, 5, 4)} {at(-6, 8, 10)} minecraft:stone",
    f"fill {at(-3, -4, -6)} {at(-2, -4, -5)} minecraft:ochre_froglight",
    f"fill {at(5, 9, -2)} {at(9, 10, 3)} minecraft:air",
    f"fill {at(6, -3, 6)} {at(10, 1, 10)} minecraft:andesite",
    f"fill {at(-8, 8, -8)} {at(-6, 8, -2)} minecraft:glow_lichen[down=true]",
] + box(-10, -3, -10, 10, 8, 10, "minecraft:water replace minecraft:air")
scene("36 iris-water-shaft B", AIR["aquifer"], f"{at(0.5, 1.5, 8.5)} 217 -10", 5000, "water", aq, also=["sun_shadows"], iris=True, render=8)
scene("16 iris-water-inside A", AIR["uwpool"], f"{at(0.5, 3.5, 7.5)} 180 10", 4000, "water", uw, also=["sun_shadows"], iris=True)
scene("16 iris-water-inside B", AIR["aquifer"], f"{at(0.5, 1.5, 8.5)} 200 15", 5000, "water", aq, also=["sun_shadows"], iris=True, render=8)

# 07 water from above
scene("07 water-above A", "shallow", f"{at(0.5, 5, 0.5)} 0 50", 6000, "water", fabulous=True)
scene("07x water-above-reloaded A", "shallow", f"{at(0.5, 5, 0.5)} 0 50", 6000, "water", ["!reload"], fabulous=True)
scene("07z water-above-noseagrass A", "shallow", f"{at(0.5, 5, 0.5)} 0 50", 6000, "water", [f"fill {at(-12, -8, -2)} {at(12, 0, 30)} minecraft:water replace minecraft:seagrass", f"fill {at(-12, -8, -2)} {at(12, 0, 30)} minecraft:water replace minecraft:tall_seagrass", f"fill {at(-12, -8, -2)} {at(12, 0, 30)} minecraft:water replace minecraft:kelp_plant", f"fill {at(-12, -8, -2)} {at(12, 0, 30)} minecraft:water replace minecraft:kelp"], fabulous=True)
scene("07y water-above-revisited A", "shallow", f"{at(0.5, 5, 0.5)} 0 50", 6000, "water", [f"tp @a {at(3000, 40, 0)}", "!wait 200"], fabulous=True)
beach = pad(24, 26, top="minecraft:sand", biome="minecraft:beach") + box(-24, -3, -24, 24, -1, 24, "minecraft:sand") + [
    f"fill {at(-6, -2, -20)} {at(14, 0, 2)} minecraft:sand",
    f"fill {at(-4, 0, -18)} {at(12, 0, 0)} minecraft:water",
    f"fill {at(-2, -1, -16)} {at(10, -1, -4)} minecraft:water",
    f"fill {at(0, -2, -14)} {at(8, -2, -8)} minecraft:water",
    f"fill {at(-4, 0, -2)} {at(-2, 0, 0)} minecraft:sand",
    f"fill {at(10, 0, -4)} {at(12, 0, 0)} minecraft:sand",
    f"fill {at(-6, 1, -12)} {at(-6, 1, -6)} minecraft:smooth_sandstone",
    f"fill {at(-7, 1, -14)} {at(-7, 2, -10)} minecraft:smooth_sandstone",
    f"fill {at(14, 1, -14)} {at(16, 2, -10)} minecraft:smooth_sandstone",
    f"place feature minecraft:jungle_tree {at(-10, 1, -6)}",
    f"place feature minecraft:jungle_tree {at(-12, 1, -14)}",
    f"place feature minecraft:mega_jungle_tree {at(16, 1, -20)}",
    f"place feature minecraft:jungle_tree {at(8, 1, -23)}",
    f"place feature minecraft:mega_jungle_tree {at(-8, 1, -24)}",
]
scene("07 water-above B", PLAINS["beach"], f"{at(14.5, 1.9, 4.5)} 130 2", 10600, "water", beach, fabulous=True, settle=160)

# Iris
trees = pad(20, 30) + [
    f"place feature minecraft:fancy_oak {at(-6, 1, -6)}",
    f"place feature minecraft:fancy_oak {at(6, 1, -10)}",
    f"place feature minecraft:fancy_oak {at(-10, 1, 6)}",
    f"place feature minecraft:oak {at(4, 1, 4)}",
    f"place feature minecraft:fancy_oak {at(12, 1, 8)}",
    f"fill {at(-2, 1, 10)} {at(-2, 5, 10)} minecraft:stone_bricks",
    f"fill {at(3, 1, 10)} {at(3, 5, 10)} minecraft:stone_bricks",
    f"fill {at(-2, 6, 10)} {at(3, 6, 10)} minecraft:stone_bricks",
]
scene("08 iris-sun-shadows A", PLAINS["trees"], f"{at(0.5, 18, -22.5)} 0 35", 3000, "sun_shadows", trees, iris=True)
scene("08 iris-sun-shadows B", FOREST, f"{at(0.5, 2.0, 0.5)} 60 -2", 2500, "sun_shadows", iris=True, render=16)
scene("09 iris-light-shafts A", PLAINS["trees"], f"{at(-18.5, 3, 0.5)} -90 -4", 600, "sun_shadows",
      also=["volumetric_fog"], push="tp:haze", iris=True)
cave = box(-14, -26, -14, 14, -10, 14, "minecraft:stone") + box(-12, -24, -12, 12, -12, 12, "minecraft:air") + [
    f"fill {at(-12, -24, -12)} {at(12, -24, 12)} minecraft:moss_block",
    f"fill {at(-12, -24, -12)} {at(-7, -19, 12)} minecraft:stone",
    f"fill {at(8, -24, -12)} {at(12, -18, 12)} minecraft:stone",
    f"fill {at(-6, -23, -3)} {at(-4, -22, 1)} minecraft:clay",
    f"fill {at(4, -11, -6)} {at(7, 1, -3)} minecraft:air",
    f"setblock {at(-1, -23, -4)} minecraft:azalea",
    f"setblock {at(2, -23, -8)} minecraft:flowering_azalea",
    f"fill {at(-2, -23, 3)} {at(-1, -23, 4)} minecraft:moss_carpet",
    f"setblock {at(0, -13, 0)} minecraft:cave_vines[berries=true]",
    f"setblock {at(0, -12, 0)} minecraft:cave_vines_plant[berries=true]",
    f"setblock {at(-4, -12, 5)} minecraft:cave_vines_plant[berries=false]",
    f"setblock {at(-4, -13, 5)} minecraft:cave_vines[berries=true]",
    f"fill {at(-3, -24, -10)} {at(-1, -24, -8)} minecraft:water",
    f"fillbiome {at(-14, -26, -14)} {at(14, -10, 14)} minecraft:lush_caves",
]
scene("09 iris-light-shafts B", PLAINS["cave"], f"{at(0.5, -20.5, 10.5)} 180 -5", 5000, "sun_shadows", cave,
      also=["volumetric_fog"], iris=True, render=8)
scene("09 iris-light-shafts B-haze", PLAINS["cave"], f"{at(0.5, -20.5, 10.5)} 180 -5", 5000, "sun_shadows", cave,
      also=["volumetric_fog"], push="tp:haze", iris=True, render=8)
copper = [
    f"fill {at(-12, -1, -8)} {at(12, -1, 8)} minecraft:smooth_stone",
    f"fill {at(-8, 0, -2)} {at(10, 0, 2)} minecraft:cut_copper",
    f"fill {at(-8, 0, -4)} {at(10, 0, -3)} minecraft:copper_block",
    f"fill {at(-8, 0, 3)} {at(10, 0, 4)} minecraft:oxidized_cut_copper",
    f"fill {at(-8, 1, -6)} {at(10, 1, -6)} minecraft:waxed_cut_copper",
    f"fill {at(-8, 2, -6)} {at(10, 3, -6)} minecraft:tuff_bricks",
    f"fill {at(-8, 4, -6)} {at(10, 4, -6)} minecraft:chiseled_tuff",
    f"fill {at(-8, 1, 6)} {at(10, 3, 6)} minecraft:exposed_cut_copper",
    f"fill {at(-2, 1, 6)} {at(0, 3, 6)} minecraft:polished_tuff",
]
scene("10 iris-block-pbr A", "fixedy 9000 160 9000", f"{at(-10.5, 2.2, 0.5)} -90 14", 1000, "pbr", copper,
      also=["sun_shadows"], iris=True)
chamber = box(-10, -1, -10, 10, 9, 10, "minecraft:tuff_bricks") + box(-9, 0, -9, 9, 8, 9, "minecraft:air") + [
    f"fill {at(-9, 0, -9)} {at(9, 0, 9)} minecraft:oxidized_cut_copper",
    f"fill {at(-9, 2, -9)} {at(9, 2, -9)} minecraft:waxed_cut_copper",
    f"fill {at(-9, 2, -9)} {at(-9, 2, 9)} minecraft:waxed_cut_copper",
    f"fill {at(9, 2, -9)} {at(9, 2, 9)} minecraft:waxed_cut_copper",
    f"fill {at(-9, 6, -9)} {at(9, 6, -9)} minecraft:chiseled_tuff",
    f"fill {at(-3, 1, -9)} {at(3, 7, -6)} minecraft:tuff_bricks",
    f"fill {at(-1, 1, -9)} {at(1, 5, -6)} minecraft:air",
    f"fill {at(-9, 1, -2)} {at(-6, 1, 3)} minecraft:oxidized_cut_copper",
    f"fill {at(-9, 2, -1)} {at(-7, 2, 2)} minecraft:oxidized_cut_copper",
    f"fill {at(6, 1, -2)} {at(9, 1, 3)} minecraft:oxidized_cut_copper",
    f"setblock {at(-8, 4, -8)} minecraft:weathered_copper_bulb[lit=true]",
    f"setblock {at(8, 4, -8)} minecraft:weathered_copper_bulb[lit=true]",
    f"setblock {at(0, 4, -5)} minecraft:weathered_copper_bulb[lit=true]",
    f"setblock {at(-8, 4, 6)} minecraft:weathered_copper_bulb[lit=true]",
    f"setblock {at(8, 4, 6)} minecraft:weathered_copper_bulb[lit=true]",
    f"fill {at(-6, 8, -6)} {at(6, 8, 6)} minecraft:polished_tuff",
    f"setblock {at(0, 1, -8)} minecraft:trial_spawner",
]
scene("10 iris-block-pbr B", AIR["chamber"], f"{at(0.5, 2.6, 8.5)} 180 8", 6000, "pbr", chamber,
      also=["sun_shadows"], iris=True, render=8)
scene("10z chamber-java B", AIR["chamber"], f"{at(0.5, 2.6, 8.5)} 180 8", 6000, "none", chamber, render=8)
scene("10y chamber-shadows-only B", AIR["chamber"], f"{at(0.5, 2.6, 8.5)} 180 8", 6000, "sun_shadows", chamber, iris=True, render=8)
sandpool = pad(12, 12) + box(-6, -3, -6, 6, 0, 6, "minecraft:smooth_sandstone") + \
    box(-5, -2, -5, 5, -2, 5, "minecraft:sand") + box(-5, -1, -5, 5, 0, 5, "minecraft:water")
scene("11 iris-water A", PLAINS["sandpool"], f"{at(0.5, 6, 8.5)} 180 45", 4000, "water", sandpool,
      also=["sun_shadows"], iris=True)
scene("11 iris-water B", PLAINS["beach"], f"{at(14.5, 1.9, 4.5)} 130 2", 10600, "water", beach,
      also=["sun_shadows"], iris=True, settle=160)
mirror = pad(12, 12) + [
    f"fill {at(-4, 0, 2)} {at(4, 0, 10)} tp:mirror",
    f"fill {at(-6, 1, 12)} {at(6, 6, 12)} minecraft:red_concrete",
    f"fill {at(-6, 1, 2)} {at(-6, 6, 12)} minecraft:blue_concrete",
    f"fill {at(6, 1, 2)} {at(6, 6, 12)} minecraft:lime_concrete",
    f"fill {at(-6, 7, 2)} {at(6, 7, 12)} minecraft:yellow_concrete",
]
scene("12 iris-reflections A", PLAINS["mirror"], f"{at(0.5, 3.5, -1.5)} 0 25", 4000, "reflections", mirror,
      also=["pbr", "sun_shadows"], iris=True)
pool = pad(16, 16, top="minecraft:sand") + box(-7, -3, -7, 7, 0, 7, "minecraft:terracotta") + \
    box(-6, -2, -6, 6, -2, 6, "minecraft:smooth_sandstone") + box(-6, -1, -6, 6, 0, 6, "minecraft:water") + [
    f"place feature minecraft:oak {at(-2, 1, -10)}",
    f"setblock {at(3, 1, -9)} minecraft:jack_o_lantern[facing=south]",
    f"setblock {at(5, 1, -9)} minecraft:jack_o_lantern[facing=south]",
    f"setblock {at(8, 1, -2)} minecraft:jack_o_lantern[facing=west]",
    f"fill {at(-6, 1, -9)} {at(-4, 1, -9)} minecraft:oak_fence",
    f"summon minecraft:iron_golem {at(-5, 1, -11)} {{NoAI:1b,Rotation:[0f,0f]}}",
]
scene("12 iris-reflections B", PLAINS["reflect"], f"{at(8.5, 1.8, 0.5)} 90 3", 10800, "reflections", pool,
      also=["pbr", "sun_shadows", "water"], iris=True)

scene("09g iris-light-shafts B-graded", PLAINS["cave"], f"{at(0.5, -20.5, 10.5)} 180 -5", 5000, "sun_shadows", cave,
      also=["volumetric_fog", "colour_grading"], iris=True, render=8)
scene("09s iris-light-shafts B-sun", PLAINS["cave"], f"{at(-5.5, -22.4, -4.5)} -90 -35", 5000, "sun_shadows", cave,
      also=["volumetric_fog", "colour_grading"], iris=True, render=8)
scene("16g iris-water-inside B-graded", AIR["aquifer"], f"{at(0.5, 1.5, 8.5)} 200 15", 5000, "water", aq,
      also=["sun_shadows", "colour_grading"], iris=True, render=8)
scene("09p iris-light-shafts B-points", PLAINS["cave"], f"{at(0.5, -20.5, 10.5)} 180 -5", 5000, "sun_shadows", cave,
      also=["volumetric_fog", "point_lights", "colour_grading"], iris=True, render=8)
scene("09q iris-light-shafts B-sun-points", PLAINS["cave"], f"{at(-5.5, -22.4, -4.5)} -90 -35", 5000, "sun_shadows", cave,
      also=["volumetric_fog", "point_lights", "colour_grading"], iris=True, render=8)
scene("16p iris-water-inside B-points", AIR["aquifer"], f"{at(0.5, 1.5, 8.5)} 200 15", 5000, "water", aq,
      also=["sun_shadows", "point_lights", "colour_grading"], iris=True, render=8)

lush = cave + [
    f"fill {at(-6, -20, -12)} {at(-2, -15, -12)} minecraft:glow_lichen[north=true] replace minecraft:air",
    f"fill {at(2, -22, -12)} {at(3, -17, -12)} minecraft:glow_lichen[north=true] replace minecraft:air",
    f"fill {at(7, -17, -9)} {at(7, -14, -6)} minecraft:glow_lichen[east=true] replace minecraft:air",
    f"fill {at(-11, -18, 2)} {at(-9, -18, 6)} minecraft:glow_lichen[down=true] replace minecraft:air",
    f"fill {at(-3, -12, -8)} {at(-1, -12, -6)} minecraft:glow_lichen[up=true] replace minecraft:air",
    f"setblock {at(3, -12, 4)} minecraft:cave_vines_plant[berries=true]",
    f"setblock {at(3, -13, 4)} minecraft:cave_vines_plant[berries=false]",
    f"setblock {at(3, -14, 4)} minecraft:cave_vines[berries=true]",
    f"setblock {at(-6, -12, -6)} minecraft:cave_vines[berries=true]",
    f"fill {at(-1, -23, -1)} {at(1, -23, 1)} minecraft:moss_carpet",
]
EVERY = ["volumetric_fog", "point_lights", "colour_grading", "pbr", "sky_scattering"]
scene("09d iris-light-shafts B-lush", PLAINS["cave"], f"{at(0.5, -20.5, 10.5)} 180 -5", 5000, "sun_shadows", lush,
      also=EVERY, iris=True, render=8)
scene("09e iris-light-shafts B-lush-graded-only", PLAINS["cave"], f"{at(0.5, -20.5, 10.5)} 180 -5", 5000, "colour_grading", lush,
      also=["volumetric_fog", "point_lights", "pbr", "sky_scattering", "sun_shadows"], iris=True, render=8)
# The copper bulbs are no point lights; a lantern and a torch are among Bedbug's own.
lit_chamber = chamber + [
    f"setblock {at(-3, 1, 1)} minecraft:lantern",
    f"setblock {at(4, 1, -3)} minecraft:torch",
]
scene("13 iris-point-lights B", AIR["chamber"], f"{at(0.5, 2.6, 8.5)} 180 8", 6000, "point_lights", lit_chamber,
      also=["pbr", "sun_shadows"], iris=True, render=8)


def lines() -> list[str]:
    return out
