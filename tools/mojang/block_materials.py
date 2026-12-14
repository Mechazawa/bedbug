#!/usr/bin/env python3
"""Writes the list of Mojang's block texture sets a client downloads and converts into labPBR maps.

Bedrock ships a texture set for most vanilla blocks under `resource_pack/textures/blocks/` of
`bedrock-samples`: a `*.texture_set.json` naming a colour layer, a metalness, emissive, roughness and
subsurface map, and now and then a normal map or a heightmap. Java has none of them. A client fetches
the repository as one archive of the pinned commit and keeps only the files listed here
(`resource.BlockMaterials`). What is committed is this list: the commit, the archive's approximate
size, a `file` line per set file and per image it names other than the colour layer, with the SHA-256
of its bytes, and a `set` line per set naming the Java block texture its maps are written under, or
`->` where Java has none.

    python3 tools/mojang/block_materials.py
    python3 tools/mojang/block_materials.py --tag v1.26.70.3 --jar <26.2 client jar>

The particle texture sets under `resource_pack/textures/particle/` are listed the same way. Each
region of a set's colour image (every 8 by 8 tile of `particles.png`, every square frame along the
longer axis of another set, and the whole image) is paired with the Java 26.2 particle texture whose
RGBA pixels equal it exactly, one `particle` line per pair: the set's path, the region's x, y, width
and height, and the Java texture. Where one Java texture equals several regions, the family (its name
without a trailing `_<n>`) decides: the row of a sheet, or the set, holding most of the family's other
members wins, and inside it the region whose column is the family's first column plus n.

A set is paired by `OVERRIDES` first, then with a Java texture of the same file name, then of the
same name with the underscores left out (`wheat_stage_1` and `wheat_stage1`). Otherwise every Bedrock
block whose `blocks.json` entry names the set through `terrain_texture.json` votes, per face, for the
texture Java's block model draws that face with, and the name with the most votes wins, ties broken by
name. Two sets paired with one Java texture leave it to the surer pairing. A set no rule pairs is
written as `->`, and has to be declared in
`src/main/resources/mcaddon/block_materials_bedrock_only.tsv` with its reason, which the unit test
`BlockMaterialsListTest` holds.
"""

import argparse
import collections
import hashlib
import io
import json
import re
import subprocess
import sys
import zipfile
from pathlib import Path

from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "census"))
from components import lenient_text  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
SAMPLES = ROOT / "scratchpad/bedrock/bedrock-samples"
LIST = ROOT / "src/main/resources/mcaddon/block_materials.tsv"
BEDROCK_ONLY = ROOT / "src/main/resources/mcaddon/block_materials_bedrock_only.tsv"
NAMES = ROOT / "src/main/java/at/ioexception/mcaddon/convert/BedrockBlockNames.java"
TAG = "v1.26.70.3"
# The size of https://codeload.github.com/Mojang/bedrock-samples/zip/<commit> for the tag above,
# which the client shows progress against: codeload sends no length.
ARCHIVE_BYTES = 169338568
BLOCKS = "resource_pack/textures/blocks"
PARTICLE = "resource_pack/textures/particle"
SET = ".texture_set.json"
# The layers a client needs: Java draws its own colour texture.
MAPS = ("metalness_emissive_roughness", "metalness_emissive_roughness_subsurface", "normal", "heightmap")

# Pairings the rules below miss or get wrong, by the set's file name.
COLOURS = {"black": "black", "blue": "blue", "brown": "brown", "cyan": "cyan", "gray": "gray", "green": "green",
           "light_blue": "light_blue", "lime": "lime", "magenta": "magenta", "orange": "orange", "pink": "pink",
           "purple": "purple", "red": "red", "silver": "light_gray", "white": "white", "yellow": "yellow"}
DOORS = {"acacia": "acacia", "birch": "birch", "dark_oak": "dark_oak", "iron": "iron", "jungle": "jungle",
         "spruce": "spruce", "wood": "oak"}
GHAST_FACES = {"back": "north", "front": "south", "left": "east", "right": "west", "top": "top",
               "bottom": "bottom", "tentacles": "tentacles"}
OVERRIDES = {
    **{f"glass_{bedrock}": f"{java}_stained_glass" for bedrock, java in COLOURS.items()},
    **{f"glass_pane_top_{bedrock}": f"{java}_stained_glass_pane_top" for bedrock, java in COLOURS.items()},
    **{f"door_{bedrock}_lower": f"{java}_door_bottom" for bedrock, java in DOORS.items()},
    **{f"door_{bedrock}_upper": f"{java}_door_top" for bedrock, java in DOORS.items()},
    **{f"dried_ghast_state_{state}_{bedrock}": f"dried_ghast_hydration_{state - 1}_{java}"
       for state in range(1, 5) for bedrock, java in GHAST_FACES.items()},
    "double_plant_fern_top": "large_fern_top",
    "double_plant_grass_top": "tall_grass_top",
    "double_plant_paeonia_top": "peony_top",
    "double_plant_rose_top": "rose_bush_top",
    "double_plant_syringa_bottom": "lilac_bottom",
    "double_plant_syringa_top": "lilac_top",
    "double_plant_sunflower_back": "sunflower_back",
    "double_plant_sunflower_front": "sunflower_front",
    "double_plant_sunflower_top": "sunflower_top",
    "furnace_front_off": "furnace_front",
    "smoker_front_off": "smoker_front",
    "blast_furnace_front_off": "blast_furnace_front",
    "dispenser_front_horizontal": "dispenser_front",
    "dropper_front_horizontal": "dropper_front",
    "observer_back_lit": "observer_back_on",
    "piston_top_normal": "piston_top",
    "pumpkin_face_off": "carved_pumpkin",
    "pumpkin_face_on": "jack_o_lantern",
    "rail_activator_powered": "activator_rail_on",
    "rail_detector_powered": "detector_rail_on",
    "rail_golden_powered": "powered_rail_on",
    "rail_normal_turned": "rail_corner",
    "stonecutter2_bottom": "stonecutter_bottom",
    "stonecutter2_saw": "stonecutter_saw",
    "stonecutter2_side": "stonecutter_side",
    "stonecutter2_top": "stonecutter_top",
    "farmland_wet": "farmland_moist",
    "dirt_podzol_side": "podzol_side",
    "dirt_podzol_top": "podzol_top",
    "melon_stem_connected": "attached_melon_stem",
    "melon_stem_disconnected": "melon_stem",
    "pumpkin_stem_connected": "attached_pumpkin_stem",
    "pumpkin_stem_disconnected": "pumpkin_stem",
    "mushroom_block_skin_red": "red_mushroom_block",
    "mushroom_block_skin_stem": "mushroom_stem",
    "cave_vines_body_berries": "cave_vines_plant_lit",
    "cave_vines_head_berries": "cave_vines_lit",
    "pointed_dripstone_down_merge": "pointed_dripstone_down_tip_merge",
    "pointed_dripstone_up_merge": "pointed_dripstone_up_tip_merge",
    "bamboo_leaf": "bamboo_large_leaves",
    "bamboo_small_leaf": "bamboo_small_leaves",
    "bamboo_sapling": "bamboo_stage0",
    "eyeblossom_blooming": "open_eyeblossom",
    "eyeblossom_eyes_blooming": "open_eyeblossom_emissive",
    "firefly_bush_firefly": "firefly_bush_emissive",
    "seagrass_doubletall_bottom_a": "tall_seagrass_bottom",
    "seagrass_doubletall_top_a": "tall_seagrass_top",
    "creaking_heart_side_active": "creaking_heart_awake",
    "creaking_heart_top_active": "creaking_heart_top_awake",
    "creaking_heart_side_dormant": "creaking_heart_dormant",
    "creaking_heart_side_inactive": "creaking_heart",
    "creaking_heart_top_inactive": "creaking_heart_top",
    "compost_ready": "composter_ready",
    "endframe_eye": "end_portal_frame_eye",
    "trip_wire_source": "tripwire_hook",
    "redstone_dust_line": "redstone_dust_line0",
    "water_still_grey": "water_still",
    "water_flow_grey": "water_flow",
    "anvil_base": "anvil",
    "itemframe_background": "item_frame",
}

# Which variables of a Java block model draw each face of Bedrock's `blocks.json`, first match first.
FACES = {
    "up": ("top", "up", "end", "all", "texture"),
    "down": ("bottom", "down", "end", "all", "texture"),
    "side": ("side", "all", "texture"),
    "north": ("front", "north", "side", "all", "texture"),
    "south": ("south", "back", "side", "all", "texture"),
    "east": ("east", "side", "all", "texture"),
    "west": ("west", "side", "all", "texture"),
}


def git(*arguments, text=True):
    return subprocess.run(["git", "-C", str(SAMPLES), *arguments], check=True, capture_output=True,
                          text=text).stdout


def default_jar():
    found = sorted((Path.home() / ".gradle/caches/fabric-loom/26.2").glob("minecraft-client.jar"))
    found += sorted((ROOT / ".gradle/loom-cache/minecraftMaven").glob("**/minecraft-merged-*-26.2.jar"))
    if not found:
        sys.exit("block_materials: no 26.2 client jar found; pass --jar")
    return found[0]


class Java:
    """Java's block textures, blockstates and models, read out of the client jar."""

    def __init__(self, jar):
        self.zip = zipfile.ZipFile(jar)
        names = self.zip.namelist()
        self.textures = {name[len("assets/minecraft/textures/block/"):-4] for name in names
                         if name.startswith("assets/minecraft/textures/block/") and name.endswith(".png")}
        self.blocks = {name[len("assets/minecraft/blockstates/"):-5] for name in names
                       if name.startswith("assets/minecraft/blockstates/") and name.endswith(".json")}
        self.particles = {name[len("assets/minecraft/textures/particle/"):-4] for name in names
                          if name.startswith("assets/minecraft/textures/particle/") and name.endswith(".png")}
        self.resolved = {}

    def read(self, path):
        try:
            return json.loads(self.zip.read(path))
        except KeyError:
            return None

    def model_textures(self, model):
        """A model's texture variables, its parents' included, each followed to a block texture."""
        model = model.removeprefix("minecraft:")
        if model in self.resolved:
            return self.resolved[model]
        body = self.read(f"assets/minecraft/models/{model}.json") or {}
        variables = dict(self.model_textures(body["parent"])) if "parent" in body else {}
        variables.update(body.get("textures", {}))
        self.resolved[model] = variables
        return variables

    @staticmethod
    def follow(variables, name):
        value = variables.get(name)
        seen = set()
        while isinstance(value, str) and value.startswith("#") and value not in seen:
            seen.add(value)
            value = variables.get(value[1:])
        if not isinstance(value, str) or value.startswith("#"):
            return None
        value = value.removeprefix("minecraft:")
        return value[len("block/"):] if value.startswith("block/") else None

    def models(self, block):
        state = self.read(f"assets/minecraft/blockstates/{block}.json") or {}
        applies = list(state.get("variants", {}).values())
        applies += [part.get("apply") for part in state.get("multipart", [])]
        out = []
        for apply in applies:
            for entry in apply if isinstance(apply, list) else [apply]:
                if entry and entry.get("model") and entry["model"] not in out:
                    out.append(entry["model"])
        return out

    def face(self, block, face):
        """The Java textures that draw one face of a block, over every model its states use."""
        found = []
        for model in self.models(block):
            variables = self.model_textures(model)
            named = next((texture for texture in (self.follow(variables, name) for name in FACES[face])
                          if texture in self.textures), None)
            if named is None:
                drawn = {self.follow(variables, name) for name in variables if name != "particle"}
                drawn = {texture for texture in drawn if texture in self.textures}
                named = drawn.pop() if len(drawn) == 1 else None
            if named is not None:
                found.append(named)
        return found


def java_names():
    """Bedrock block ids to Java's, from the tables in `BedrockBlockNames`."""
    source = NAMES.read_text()
    table = {}
    for bedrock, java in re.findall(r'Map\.entry\("([a-z0-9_]+)", "([a-z0-9_]+)(?:\[[^"]*\])?"\)', source):
        table.setdefault(bedrock, java)
    return table


def texture_paths(entry):
    """Every texture path a `terrain_texture.json` entry names, in whatever shape it is written."""
    if isinstance(entry, str):
        return [entry]
    if isinstance(entry, list):
        return [path for item in entry for path in texture_paths(item)]
    if isinstance(entry, dict):
        if "path" in entry:
            return [entry["path"]]
        return [path for key in ("textures", "variations") if key in entry for path in texture_paths(entry[key])]
    return []


def votes(commit, java):
    """Per Bedrock texture path, the Java textures that draw it, one vote per block face.

    A `terrain_texture.json` key naming one texture votes in the first count. A key naming several,
    one per data value, cannot say which of them a Java model's face is, so it votes in the second,
    which decides only where the first has nothing.
    """
    terrain = lenient_text(git("show", f"{commit}:resource_pack/textures/terrain_texture.json"))["texture_data"]
    keys = {key: set(texture_paths(entry)) for key, entry in terrain.items()}

    names = java_names()
    single = collections.defaultdict(collections.Counter)
    several = collections.defaultdict(collections.Counter)
    blocks = lenient_text(git("show", f"{commit}:resource_pack/blocks.json"))
    for bedrock, entry in sorted(blocks.items()):
        if not isinstance(entry, dict) or "textures" not in entry:
            continue
        block = bedrock if bedrock in java.blocks else names.get(bedrock)
        if block not in java.blocks:
            continue
        textures = entry["textures"]
        faces = textures.items() if isinstance(textures, dict) else ((face, textures) for face in FACES)
        for face, key in faces:
            if face not in FACES or key not in keys:
                continue
            counted = single if len(keys[key]) == 1 else several
            for path in keys[key]:
                for texture in java.face(block, face):
                    counted[path][texture] += 1
    return single, several


def pair(texture, java, single, several):
    """The Java texture a set's maps belong to and how sure the pairing is, as a sortable rank."""
    name = texture.rsplit("/", 1)[1]
    if name in OVERRIDES:
        return OVERRIDES[name], (4, 0)
    if name in java.textures:
        return name, (3, 0)
    squashed = {candidate.replace("_", ""): candidate for candidate in sorted(java.textures, reverse=True)}
    if name.replace("_", "") in squashed:
        return squashed[name.replace("_", "")], (2, 0)
    path = "textures/blocks/" + texture[len(BLOCKS) + 1:]
    for rank, counted in ((1, single), (0, several)):
        if counted.get(path):
            best, count = sorted(counted[path].items(), key=lambda vote: (-vote[1], vote[0]))[0]
            return best, (rank, count)
    return None, (-1, 0)


def family(name):
    """A particle texture's family and its index in it: `spell_4` is (`spell`, 4), `flame` is (`flame`, 0)."""
    match = re.fullmatch(r"(.*)_(\d+)", name)
    return (match.group(1), int(match.group(2))) if match else (name, 0)


def regions(path, image):
    """Every region of a set's colour image a Java particle texture may equal, as
    (group, column, x, y, width, height). The tiles of one row of a sheet, or the frames of one strip,
    share a group."""
    width, height = image.size
    found = [((path, "whole"), 0, 0, 0, width, height)]
    if path.endswith("/particles"):
        found += [((path, str(y)), x // 8, x, y, 8, 8) for y in range(0, height, 8) for x in range(0, width, 8)]
    elif width != height:
        side = min(width, height)
        for index in range(max(width, height) // side):
            x, y = (index * side, 0) if width > height else (0, index * side)
            found.append(((path, "strip"), index, x, y, side, side))
    return found


def particle_pairs(commit, held, java):
    """The `particle` lines: every region of Mojang's particle sets that equals a Java particle texture."""
    jar = {name: Image.open(io.BytesIO(java.zip.read(f"assets/minecraft/textures/particle/{name}.png")))
           .convert("RGBA") for name in sorted(java.particles)}
    candidates = collections.defaultdict(list)
    for path in sorted(p for p in held if p.startswith(PARTICLE) and p.endswith(SET)):
        texture = path[:-len(SET)]
        image_path = next((f"{texture}{extension}" for extension in (".png", ".tga")
                           if f"{texture}{extension}" in held), None)
        if image_path is None:
            continue
        image = Image.open(io.BytesIO(git("show", f"{commit}:{image_path}", text=False))).convert("RGBA")
        for group, column, x, y, width, height in regions(texture, image):
            crop = image.crop((x, y, x + width, y + height)).tobytes()
            for name, picture in jar.items():
                if picture.size == (width, height) and picture.tobytes() == crop:
                    candidates[name].append((group, column, texture, x, y, width, height))

    families = collections.defaultdict(list)
    for name in candidates:
        families[family(name)[0]].append(name)

    chosen = []
    for members in families.values():
        scores = collections.Counter(group for name in members for group in {c[0] for c in candidates[name]})
        groups = {name: min({c[0] for c in candidates[name]}, key=lambda g: (-scores[g], g)) for name in members}
        inside = {name: [c for c in candidates[name] if c[0] == groups[name]] for name in members}
        bases = collections.Counter(c[1] - family(name)[1] for name in members for c in inside[name])
        base = min(bases, key=lambda b: (-bases[b], b))
        for name in sorted(members):
            entries = inside[name]
            entry = next((c for c in entries if c[1] == base + family(name)[1]), None) or sorted(entries)[0]
            chosen.append((entry[2], entry[3], entry[4], entry[5], entry[6], name))
    return sorted(chosen)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--tag", default=TAG)
    parser.add_argument("--jar", type=Path, default=None)
    parser.add_argument("--archive-bytes", type=int, default=ARCHIVE_BYTES)
    arguments = parser.parse_args()

    if not SAMPLES.is_dir():
        sys.exit(f"block_materials: no checkout at {SAMPLES}; run tools/census/fetch.sh")
    try:
        commit = git("rev-parse", arguments.tag + "^{commit}").strip()
    except subprocess.CalledProcessError:
        git("fetch", "--depth", "1", "origin", f"refs/tags/{arguments.tag}:refs/tags/{arguments.tag}")
        commit = git("rev-parse", arguments.tag + "^{commit}").strip()
    java = Java(arguments.jar or default_jar())

    held = set(git("ls-tree", "-r", "--name-only", commit, "--", BLOCKS, PARTICLE).splitlines())
    sets = sorted(path for path in held if path.endswith(SET))
    single, several = votes(commit, java)

    files, pairs = [], []
    for path in sets:
        body = lenient_text(git("show", f"{commit}:{path}"))["minecraft:texture_set"]
        directory = path.rsplit("/", 1)[0]
        files.append(path)
        for layer in MAPS:
            name = body.get(layer)
            if not isinstance(name, str) or name.startswith("#"):
                continue
            files += [image for image in (f"{directory}/{name}.png", f"{directory}/{name}.tga") if image in held][:1]

        if not path.startswith(BLOCKS):
            continue
        texture = path[:-len(SET)]
        java_name, rank = pair(texture, java, single, several)
        pairs.append((texture, java_name, rank))

    # Two sets on one Java texture: the surer pairing keeps it, then the first by path.
    winners = {}
    for texture, java_name, rank in sorted(pairs, key=lambda entry: (-entry[2][0], -entry[2][1], entry[0])):
        if java_name:
            winners.setdefault(java_name, texture)
    kept = {texture: java_name if java_name and winners[java_name] == texture else None
            for texture, java_name, _ in pairs}

    lines = [f"commit\t{commit}", f"archive\t{arguments.archive_bytes}"]
    for path in sorted(set(files)):
        blob = git("show", f"{commit}:{path}", text=False)
        lines.append(f"file\t{path}\t{hashlib.sha256(blob).hexdigest()}\t{len(blob)}")
    lines += [f"set\t{texture}\t{java_name or '->'}" for texture, java_name in sorted(kept.items())]
    particles = particle_pairs(commit, held, java)
    lines += ["particle\t" + "\t".join(str(field) for field in entry) for entry in particles]
    LIST.write_text("\n".join(lines) + "\n")

    declared = set()
    if BEDROCK_ONLY.is_file():
        declared = {line.split("\t")[1] for line in BEDROCK_ONLY.read_text().splitlines()
                    if line and not line.startswith("#")}
    unpaired = sorted(texture for texture, java_name in kept.items() if not java_name)
    mapped = len(kept) - len(unpaired)
    print(f"block_materials: {len(kept)} sets of {arguments.tag} ({commit[:8]}), {mapped} paired with a Java "
          f"texture, {len(unpaired)} Bedrock's own; {len(set(files))} files listed in {LIST.relative_to(ROOT)}")
    print(f"block_materials: {len(particles)} particle regions paired with a Java particle texture")
    for texture in unpaired:
        if texture not in declared:
            print(f"  undeclared: {texture}")
    for texture in sorted(declared - set(unpaired)):
        print(f"  declared and paired: {texture}")


if __name__ == "__main__":
    main()
