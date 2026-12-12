#!/usr/bin/env python3
"""Builds the Bedbug Vibrant Visuals Tour, an add-on that walks a player through every effect.

Every scene is built by the add-on itself, on a stage of its own far from spawn, from function
lines both editions accept, so a fresh world of any seed shows the same tour in Bedrock and in Java
through Bedbug. A guide book, given on joining and kept in the inventory, opens the tour's menu.

Everything it ships is written here: the manifests, the item and block definitions, the fogs, the
language file and the script live under `pack/`; the stage functions and the scene list are written
by `stages.py` and the table below; every texture is painted by `icons.py` and `materials.py`, and
the pack icon is drawn by `pack_icon.py`.

    python3 tools/vvtour/build.py                   # build/vvtour/bedbug-vibrant-visuals-tour.mcaddon
    python3 tools/vvtour/build.py --version 26.3    # and into that version's addons/
    python3 tools/vvtour/build.py --check           # and check every block against Bedrock's list
    python3 tools/vvtour/build.py --capture-scenes build/vvtour/scenes.txt   # a capture.py scene file
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from dataclasses import dataclass
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "testpack"))

from build import ROOT, pack_files, png, write_addon  # noqa: E402
from icons import ICONS  # noqa: E402
from pack_icon import TOUR  # noqa: E402
from pack_icons import ICON_SIZE, enlarged  # noqa: E402
from materials import MATERIALS  # noqa: E402
from stages import STAGES  # noqa: E402

BEHAVIOUR, RESOURCES = "Vibrant Visuals Tour BP", "Vibrant Visuals Tour RP"
OUT = ROOT / "build" / "vvtour" / "bedbug-vibrant-visuals-tour.mcaddon"
BLOCK_LIST = ROOT / "scratchpad" / "bedrock" / "bedrock-samples" / "metadata" / "vanilladata_modules" / "mojang-blocks.json"

# Where each fixed stage stands: far from spawn, 512 blocks apart, the floors under the clouds.
ROW_X, ROW_Z, FLOOR_Y = 12000, 12000, 150
FIXED = {name: (ROW_X + 512 * index, FLOOR_Y + (60 if name == "overlook" else 0), ROW_Z)
         for index, name in enumerate(("garden", "overlook", "hall", "grove", "lagoon", "courtyard", "gallery",
                                       "street", "tunnel"))}

# The Java parts every capture draws, as the pair rig draws them.
CAPTURE_PARTS = ("colour_grading", "sky_scattering", "volumetric_fog", "water", "pbr", "sun_shadows", "point_lights",
                 "reflections:ray_traced")


@dataclass(frozen=True)
class Scene:
    """One stop of the tour: where the player stands on which stage, when, and what to look at."""
    id: str
    name: str
    description: str
    look: str
    stage: str
    view: tuple[float, float, float, float, float]
    time: int
    fog: str = "vvtour:clear_air"
    weather: str = "clear"
    survey: str = ""

    def data(self) -> dict:
        stage = STAGES[self.stage]
        return {"id": self.id, "name": self.name, "description": self.description, "look": self.look,
                "icon": f"textures/vvtour/ui/{self.id}", "stage": self.stage, "origin": FIXED.get(self.stage),
                "survey": self.survey or None, "corners": stage.corners, "view": self.view, "time": self.time,
                "fog": self.fog, "weather": self.weather, "underwater": self.id == "underwater"}


SCENES = (
    Scene("shadows", "Sun shadows", "Morning sun through a slatted pergola.",
          "Look at the striped shadow the pergola throws across the stone floor.",
          "garden", (15.8, 3, -6.5, 90, 22), 1500),
    Scene("noon", "Midday sky and clouds", "The sky over a sea of clouds.",
          "Look at the glow round the sun, the blue that pales toward the horizon and the clouds below.",
          "overlook", (0.5, 0, 0.5, -100, -18), 4000),
    Scene("sunset", "Sunset", "The sun going down in the west.",
          "Look at the glow round the sun and the warm light on the tower.",
          "overlook", (0.5, 0, 0.5, 90, -4), 12600),
    Scene("night", "Night and moon", "Moonlight over the land.",
          "Look at the moon, the stars and the moonlit clouds below.",
          "overlook", (0.5, 0, 0.5, -90, -27), 16500),
    Scene("shafts", "Light shafts", "Sunbeams through a broken roof.",
          "Look at the beams of sunlight in the haze of the hall.",
          "hall", (0.5, 0, 9.5, 180, -12), 3500, fog="vvtour:hall_haze"),
    Scene("fog", "Dense fog", "Mist at sunrise over a forest path.",
          "Look how the lanterns and trees fade into the mist toward the sun.",
          "grove", (-29.5, 0, 4.5, -90, -3), 23700, fog="vvtour:grove_mist"),
    Scene("lagoon", "Water from above", "Waves, caustics and the colour of the water.",
          "Look at the waves, the light patterns on the sand and the sun glittering on the water.",
          "lagoon", (15.3, 8, 0.5, 90, 24), 10500),
    Scene("underwater", "Under water", "The view from under the surface.",
          "Look at the light lines on the floor and the bright window in the surface above.",
          "lagoon", (9.5, -6, 0.5, 90, -14), 10500),
    Scene("reflections", "Reflections", "A mirror floor and a still pool.",
          "Look at the columns and the red wall in the polished floor and the sky in the pool.",
          "courtyard", (0.5, 0, 9.5, 180, 8), 11000),
    Scene("materials", "Materials", "Blocks made for this tour, not vanilla blocks.",
          "The blocks on the plinths are made for this tour. Vanilla metals and gems are on the shelf "
          "behind. Look at how each block catches the light.",
          "gallery", (0.5, 0, 3.5, 180, 4), 10500),
    Scene("lights", "Block lights", "Lanterns, torches and soul fire at night.",
          "Look at the warm and the blue light on the street and the walls.",
          "street", (0.5, 0, 12.5, 180, 4), 18000),
    Scene("cave", "Cave to daylight", "Exposure from a dark tunnel to a bright meadow.",
          "Walk toward the exit and watch the light adjust as you come out.",
          "tunnel", (0.5, 0, 1.5, 180, 0), 6000),
    Scene("rain", "Rain", "A rain shower over a garden terrace.",
          "Look at the rain falling past the terrace and the grey light of the storm.",
          "terrace", (0.5, 0, 2.5, 180, 0), 6000, fog="vvtour:rain_air", weather="rain", survey="rain"),
    Scene("snow", "Snow", "Snow falling on a garden terrace.",
          "Look at the snow falling past the terrace. Snow falls only in a cold biome.",
          "terrace", (0.5, 0, 2.5, 180, 0), 6000, fog="vvtour:snow_air", weather="rain", survey="snow"),
)


def stage_function(name: str) -> bytes:
    return ("\n".join(STAGES[name].lines) + "\n").encode()


def stage_versions() -> dict[str, str]:
    """A short digest per stage, so the script builds a stage again when its function changed."""
    return {name: hashlib.sha256(stage_function(name)).hexdigest()[:12] for name in STAGES}


def scene_module() -> bytes:
    text = ("// Written by tools/vvtour/build.py from its scene table.\n"
            f"export const SCENES = {json.dumps([scene.data() for scene in SCENES], indent=2)};\n"
            f"export const STAGE_VERSIONS = {json.dumps(stage_versions(), indent=2)};\n")
    return text.encode()


def texture_set(material) -> bytes:
    return json.dumps({"format_version": "1.21.30", "minecraft:texture_set": {
        "color": material.name, "metalness_emissive_roughness": material.name + "_mer",
        "normal": material.name + "_normal"}}, indent=2).encode()


def block_definition(material) -> bytes:
    # Bedrock draws a block that names no geometry from blocks.json alone and never reads its
    # material instances, so the block shows the missing tile.
    components = {
        "minecraft:geometry": "minecraft:geometry.full_block",
        "minecraft:material_instances": {"*": {"texture": "vvtour_" + material.name, "render_method": "opaque"}},
        "minecraft:destructible_by_mining": {"seconds_to_destroy": 1.5},
    }
    if material.light:
        components["minecraft:light_emission"] = material.light
    return json.dumps({"format_version": "1.21.40", "minecraft:block": {
        "description": {"identifier": "vvtour:" + material.name, "menu_category": {"category": "construction"}},
        "components": components}}, indent=2).encode()


def terrain_textures() -> bytes:
    return json.dumps({"resource_pack_name": "vvtour", "texture_name": "atlas.terrain", "padding": 8,
                       "num_mip_levels": 4, "texture_data": {
                           "vvtour_" + material.name: {"textures": f"textures/blocks/vvtour/{material.name}"}
                           for material in MATERIALS}}, indent=2).encode()


def addon_contents() -> dict[str, bytes]:
    packed = {f"{inside}/{name}": body for source, inside in (("behaviour", BEHAVIOUR), ("resources", RESOURCES))
              for name, body in pack_files(HERE / "pack" / source).items()}
    painted = {f"{RESOURCES}/{name}": png(size, size, paint) for name, size, paint in ICONS}
    icon = png(ICON_SIZE, ICON_SIZE, enlarged(TOUR))
    icons = {f"{inside}/pack_icon.png": icon for inside in (BEHAVIOUR, RESOURCES)}
    functions = {f"{BEHAVIOUR}/functions/vvtour/stage/{name}.mcfunction": stage_function(name) for name in STAGES}
    blocks = {f"{BEHAVIOUR}/blocks/{material.name}.json": block_definition(material) for material in MATERIALS}
    textures = {}
    for material in MATERIALS:
        folder = f"{RESOURCES}/textures/blocks/vvtour/{material.name}"
        textures[folder + ".png"] = png(16, 16, material.colour_texel)
        textures[folder + "_mer.png"] = png(16, 16, material.mer_texel)
        textures[folder + "_normal.png"] = png(16, 16, material.normal_texel)
        textures[folder + ".texture_set.json"] = texture_set(material)
    written = {f"{BEHAVIOUR}/scripts/scenes.js": scene_module(),
               f"{RESOURCES}/textures/terrain_texture.json": terrain_textures()}
    return packed | painted | icons | functions | blocks | textures | written


def check_blocks() -> list[str]:
    """Each block name and state a stage writes that Bedrock's own block list does not hold."""
    if not BLOCK_LIST.is_file():
        return [f"no block list at {BLOCK_LIST}; run bash tools/census/fetch.sh"]
    listed = {block["name"]: {state["name"] for state in block.get("properties", [])}
              for block in json.loads(BLOCK_LIST.read_text())["data_items"]}
    own = {"vvtour:" + material.name for material in MATERIALS}
    problems = []
    for stage in STAGES.values():
        for line in stage.lines:
            rest = line.split(" ", 7 if line.startswith("fill") else 4)[-1]
            block, states = re.match(r'(\S+)(?: \[([^\]]*)\])?', rest).groups()
            if block in own:
                continue
            if block not in listed:
                problems.append(f"{stage.name}: unknown block {block}")
                continue
            for state in (part.split("=")[0].strip('" ') for part in (states or "").split(",") if part):
                if state not in listed[block]:
                    problems.append(f"{stage.name}: {block} has no state {state}")
    return sorted(set(problems))


def capture_lines() -> list[str]:
    """A scene file for `tools/capture/capture.py --scene-file`, one picture per scene."""
    lines = []
    for index, scene in enumerate(SCENES, start=1):
        x, y, z, yaw, pitch = scene.view
        lines.append(f"scene {index:02d} {scene.id}")
        if scene.survey:
            biome = "minecraft:plains" if scene.survey == "rain" else "minecraft:snowy_plains"
            lines.append(f"anchor biome {biome} {ROW_X} {ROW_Z - 2000}")
            lines.append("setup execute as @p run bedrock scriptevent vvtour:go %s ${x} ${z}" % scene.id)
            lines.append(f"view ${{x+{x}}} {FLOOR_Y + y} ${{z+{z}}} {yaw} {pitch}")
        else:
            origin = FIXED[scene.stage]
            lines.append("anchor fixedy %d %d %d" % origin)
            lines.append(f"setup execute as @p run bedrock scriptevent vvtour:go {scene.id}")
            lines.append(f"view ${{x+{x}}} ${{y+{y}}} ${{z+{z}}} {yaw} {pitch}")
        # The script builds the stage and moves the player itself; the picture waits for both.
        lines.append("setup !wait 200")
        lines += [f"time {scene.time}", "toggle none", "also " + " ".join(CAPTURE_PARTS), f"weather {scene.weather}",
                  "iris", "render 16", "settle 100", "fov 70", "clouds fancy", ""]
    return lines


def main() -> int:
    parser = argparse.ArgumentParser(description=(__doc__ or "").splitlines()[0])
    parser.add_argument("--out", type=Path, default=OUT, help="where to write the archive")
    parser.add_argument("--version", action="append", default=[],
                        help="also copy it into versions/<version>/run/addons; repeatable")
    parser.add_argument("--check", action="store_true", help="check every block against Bedrock's block list")
    parser.add_argument("--capture-scenes", type=Path, help="also write a scene file for capture.py")
    arguments = parser.parse_args()

    if arguments.check:
        problems = check_blocks()
        print("\n".join(problems) or "every block and state is in Bedrock's list")
        if problems:
            return 1
    contents = addon_contents()
    write_addon(contents, arguments.out)
    print(f"{arguments.out} ({len(contents)} files, {arguments.out.stat().st_size} bytes)")
    for version in arguments.version:
        addons = ROOT / "versions" / version / "run" / "addons"
        if not addons.parent.is_dir():
            raise SystemExit(f"no such version: {version}")
        addons.mkdir(exist_ok=True)
        (addons / arguments.out.name).write_bytes(arguments.out.read_bytes())
        print(addons / arguments.out.name)
    if arguments.capture_scenes:
        arguments.capture_scenes.parent.mkdir(parents=True, exist_ok=True)
        arguments.capture_scenes.write_text("\n".join(capture_lines()))
        print(arguments.capture_scenes)
    return 0


if __name__ == "__main__":
    sys.exit(main())
