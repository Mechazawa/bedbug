#!/usr/bin/env python3
"""Photographs the Vibrant Visuals scenes and measures the pictures, before a rendering release.

The tests assert numbers a change was written against; a picture shows what they never asked
about. A release that touches rendering, lighting, colour grading, the sky, water or the shader pack
is tagged only once this capture has been looked at and looks right.

The scenes are lit and graded by Mojang's own files. The test pack is copied, and Mojang's
`atmospherics/`, `lighting/`, `color_grading/` and `water/` files from `bedrock-samples` replace its
own, with client biome files naming, for each Java biome a scene uses, the collections and fog
Mojang's client biome of that biome names. Each copied entry gets one key Mojang's has not, so the
mod does not leave it to Java as an unchanged copy. LabPBR `_s` maps for the copper and tuff blocks
are made from Mojang's `_mers` maps and loaded through a mod of their own. None of it is committed:
it is built under `build/capture/<version>/work/` on every run.

    python3 tools/capture/capture.py                          # every scene on 26.2
    python3 tools/capture/capture.py --only 02,09             # the scenes with those tags
    python3 tools/capture/capture.py --against <old capture>  # and what moved since
    python3 tools/capture/capture.py --fetch-references       # and Bedrock's pictures beside them
    python3 tools/capture/capture.py --measure-only --against <old capture>
    python3 tools/capture/capture.py --addon <file.mcaddon> --scene-file <scenes>   # that add-on alone

Pictures land in `build/capture/<version>/` as `<tag>-<label>-<off|on>.png`, with `means.md` giving
the mean colour of the whole frame and of its top 30, middle 30 to 65 and low 65 to 100 percent of
rows. `--against` prints each region's change from an earlier capture and flags any channel moving
more than `--threshold`. The Bedrock pictures are Minecraft Wiki files and are downloaded at run time
into `scratchpad/capture-references/`, never committed; `--references <dir>` reads them from a
directory instead, by the wiki name or as `<nn>-<feature>-bedrock[-<variant>].<ext>`. With either,
`means.md` also lists each scene B picture less its Bedrock picture, region by region.

The pictures are taken in a saved world, because Java does not place a world's features in the same
order on every run and two worlds made from one seed differ in their trees. The first capture makes
it and keeps an untouched copy as `world/` beside the pictures; `--against` takes that capture's
world and `--world <dir>` names one, so two captures of one commit match.

It needs `scratchpad/bedrock/bedrock-samples` (`bash tools/census/fetch.sh`), Pillow, a display and
Iris among the companion mods. The run takes one `minecraft-client` slot and about twenty minutes.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.request
import zipfile
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageStat

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(ROOT / "tools" / "census"))

import scenes
from components import lenient, lenient_text

SAMPLES = ROOT / "scratchpad" / "bedrock" / "bedrock-samples" / "resource_pack"
REFERENCE_CACHE = ROOT / "scratchpad" / "capture-references"
CAPTURE_CLASS = "at.ioexception.mcaddon.clientgametest.CaptureClientGameTest"

# Each Java biome a scene stands in, and the Bedrock client biome whose files it takes.
BIOMES = {
    "desert": "desert", "ice_spikes": "ice_plains_spikes", "old_growth_pine_taiga": "mega_taiga",
    "old_growth_spruce_taiga": "redwood_taiga_mutated", "taiga": "taiga", "lush_caves": "lush_caves",
    "beach": "beach", "forest": "forest", "plains": "plains", "cherry_grove": "cherry_grove",
    "birch_forest": "birch_forest", "meadow": "meadow", "ocean": "ocean", "jungle": "jungle",
    "dark_forest": "roofed_forest", "sunflower_plains": "sunflower_plains", "river": "river",
    "savanna": "savanna", "frozen_river": "frozen_river", "snowy_plains": "ice_plains",
    "deep_ocean": "deep_ocean", "lukewarm_ocean": "lukewarm_ocean", "deep_lukewarm_ocean": "deep_lukewarm_ocean",
    "warm_ocean": "warm_ocean", "cold_ocean": "cold_ocean", "deep_cold_ocean": "deep_cold_ocean",
    "stony_shore": "stone_beach", "windswept_hills": "extreme_hills", "flower_forest": "flower_forest",
    "pale_garden": "pale_garden",
}

# The Bedrock picture each scene B is framed to match, by scene tag: Minecraft Wiki file names.
@dataclass(frozen=True)
class Reference:
    """The Bedrock picture a scene B is framed to match: its Minecraft Wiki file, and the name a local
    copy may carry instead, `<nn>-<feature>-bedrock[-<variant>].<ext>` with any number."""
    wiki: str
    feature: str
    variant: str = ""

    def find(self, directory: Path) -> Path | None:
        """The wiki file in the directory, else the local copy named for the feature and variant."""
        if (directory / self.wiki).exists():
            return directory / self.wiki
        wanted = self.feature + "-bedrock" + ("-" + self.variant if self.variant else "")
        return next((path for path in sorted(directory.iterdir())
                     if re.sub(r"^\d+[a-z]?-", "", path.stem) == wanted), None)


REFERENCES = {
    "01": Reference("Cold_vibrant_comparison.jpg", "colour-grading", "cold"),
    "02": Reference("Vibrant_Visuals_temperate_biomes_sky.png", "sky-scattering-noon"),
    "03": Reference("Desert_sunset_VV.png", "sky-scattering-sunset"),
    "04": Reference("Shadows_on_trees_VV.png", "volumetric-fog"),
    "05": Reference("Ari_leads_mobs.jpeg", "pbr"),
    "07": Reference("VV_beach.png", "water-above-shallow"),
    "08": Reference("Dappled_Forest_Vibrant_Visuals.png", "iris-sun-shadows"),
    "09": Reference("Light_falling_into_lush_cave.png", "iris-light-shafts"),
    "10": Reference("Trial_Chambers_Vibrant_Visuals.png", "iris-block-pbr"),
    "11": Reference("VV_beach.png", "water-above-shallow"),
    "12": Reference("Vibrant_Visuals_reflections_ultra.png", "iris-reflections"),
    "13": Reference("Trial_Chambers_Vibrant_Visuals.png", "iris-block-pbr"),
    "16": Reference("Vibrant_Visuals_aquifer.png", "water-inside"),
}

# The pictures that come out in one of two looks per run, up to TWO_LOOKS_SPREAD apart in a channel:
# lit water and cave scenes, the cause not yet found. A move within the spread is marked as that.
TWO_LOOKS = ("16-iris-water-inside-B", "16g-iris-water-inside-B", "16p-iris-water-inside-B",
             "36-iris-water-shaft-B", "09-iris-light-shafts-B-on",
             "09g-iris-light-shafts-B", "09p-iris-light-shafts-B")
TWO_LOOKS_SPREAD = 10

REGIONS = (("all", 0.0, 1.0), ("top", 0.0, 0.3), ("mid", 0.3, 0.65), ("low", 0.65, 1.0))


@dataclass(frozen=True)
class Means:
    """The mean colour of each region of one picture."""

    regions: dict[str, tuple[int, int, int]]

    @classmethod
    def of(cls, path: Path) -> Means:
        image = Image.open(path).convert("RGB")
        width, height = image.size
        return cls({name: tuple(round(value) for value in ImageStat.Stat(
            image.crop((0, int(height * top), width, int(height * bottom)))).mean)
            for name, top, bottom in REGIONS})

    def row(self) -> list[str]:
        return ["%d/%d/%d" % self.regions[name] for name, _, _ in REGIONS]

    def largest_move(self, earlier: Means) -> int:
        return max(abs(now - then) for name in self.regions
                   for now, then in zip(self.regions[name], earlier.regions[name]))

    def moves(self, earlier: Means) -> list[str]:
        return ["%+d/%+d/%+d" % tuple(now - then for now, then in zip(self.regions[name], earlier.regions[name]))
                for name, _, _ in REGIONS]


def table(header: list[str], rows: list[list[str]]) -> str:
    lines = ["| " + " | ".join(header) + " |", "|" + "---|" * len(header)]
    return "\n".join(lines + ["| " + " | ".join(row) + " |" for row in rows]) + "\n"


def marked_copy(source: Path, target: Path) -> None:
    """Mojang's file with one key added, so the mod does not leave it to Java as Mojang's own copy."""
    data = lenient(source)
    body = next(key for key in data if key.startswith("minecraft:"))
    data[body]["capture_only"] = 1
    target.write_text(json.dumps(data, indent=2))


def build_pack(work: Path) -> None:
    """The test pack with Mojang's lighting, grading, sky, water and fog, built into `work/addons/`."""
    source = work / "testpack"
    shutil.copytree(ROOT / "tools" / "testpack", source, ignore=shutil.ignore_patterns("__pycache__"))
    resources = source / "pack" / "resources"
    for kind in ("atmospherics", "lighting", "color_grading", "water"):
        folder = resources / kind
        for own in folder.glob("*.json"):
            if "glade" not in own.name:
                own.unlink()
        for mojang in (SAMPLES / kind).glob("*.json"):
            # The whole-world collection of these two kinds is found by its file name.
            whole = mojang.name in ("color_grading.json", "water.json")
            marked_copy(mojang, folder / (mojang.name if whole else "mojang_" + mojang.name))

    fogs = {}
    for fog in (SAMPLES / "fogs").glob("*.json"):
        try:
            fogs[lenient(fog)["minecraft:fog_settings"]["description"]["identifier"]] = fog
        except (ValueError, KeyError) as failure:
            print(f"capture: passing over Mojang's {fog.name}: {failure}")
    for java, bedrock in BIOMES.items():
        components = lenient(SAMPLES / "biomes" / f"{bedrock}.client_biome.json")["minecraft:client_biome"]["components"]
        kept = {key: value for key, value in components.items() if key.endswith("_identifier")}
        fog = components.get("minecraft:fog_appearance", {}).get("fog_identifier")
        if fog in fogs:
            kept["minecraft:fog_appearance"] = {"fog_identifier": fog}
            marked_copy(fogs[fog], resources / "fogs" / ("mojang_" + fogs[fog].name))
        client_biome = {"format_version": "1.21.120", "minecraft:client_biome": {
            "description": {"identifier": "minecraft:" + java}, "components": kept}}
        (resources / "biomes" / f"capture_{java}.client_biome.json").write_text(json.dumps(client_biome, indent=2))

    # A pale haze the fog scenes push, thick below 80 and gone above 170.
    haze_file = resources / "fogs" / "haze.fog.json"
    haze = json.loads(haze_file.read_text())
    volumetric = haze["minecraft:fog_settings"]["volumetric"]
    volumetric["density"]["air"] = {"max_density": 0.5, "zero_density_height": 170.0, "max_density_height": 80.0}
    volumetric["media_coefficients"]["air"] = {"scattering": [0.040, 0.045, 0.052], "absorption": [0, 0, 0]}
    volumetric["henyey_greenstein_g"]["air"] = {"henyey_greenstein_g": 0.6}
    haze_file.write_text(json.dumps(haze, indent=2))

    # The glade's test fog is orange, and Java blends a nearby biome's fog into the sky.
    glade_file = source / "pack" / "behaviour" / "biomes" / "glade.biome.json"
    glade = json.loads(glade_file.read_text())
    del next(value for key, value in glade.items() if key.startswith("minecraft:"))["components"][
        "minecraft:replace_biomes"]
    glade_file.write_text(json.dumps(glade, indent=2))

    built = subprocess.run([sys.executable, str(source / "build.py"), "--out",
                            str(work / "addons" / "test-addon.mcaddon")], capture_output=True, text=True)
    if built.returncode != 0:
        sys.exit(f"capture: the capture pack would not build:\n{built.stdout}{built.stderr}")


def build_mod(work: Path, mojang_maps: bool) -> None:
    """A mod naming the capture as its client game test, with labPBR maps of Mojang's copper and tuff
    when `mojang_maps` asks for them."""
    mod = work / "mod"
    textures = mod / "assets" / "minecraft" / "textures" / "block"
    textures.mkdir(parents=True)
    (mod / "fabric.mod.json").write_text(json.dumps({
        "schemaVersion": 1, "id": "mcaddon-capture", "version": "1.0.0", "name": "Vibrant Visuals capture",
        "environment": "client", "depends": {"mcaddon-gametest": "*"},
        "entrypoints": {"fabric-client-gametest": [CAPTURE_CLASS]}}, indent=2))
    sources = [path for path in (SAMPLES / "textures" / "blocks").glob("*_mers.tga")
               if mojang_maps and ("copper" in path.name or "tuff" in path.name)]
    for source in sources:
        specular(Image.open(source).convert("RGBA")).save(textures / (source.name[:-len("_mers.tga")] + "_s.png"))


def specular(mers: Image.Image) -> Image.Image:
    """A metalness, emissive, roughness and subsurface map as labPBR `_s`, as `TextureSet` writes one."""
    metalness, emissive, roughness, subsurface = mers.split()
    return Image.merge("RGBA", (
        roughness.point(lambda value: round(255 * (1 - (value / 255) ** 0.5))),
        metalness.point(lambda value: 255 if value == 255 else max(10, value * 229 // 255)),
        subsurface.point(lambda value: 0 if value == 0 else 65 + value * 190 // 255),
        emissive.point(lambda value: 255 if value == 0 else min(254, value))))


def display_environment() -> dict[str, str]:
    environment = dict(os.environ)
    environment.setdefault("ALSOFT_DRIVERS", "null")
    if "DISPLAY" not in environment:
        authorities = sorted(Path(f"/run/user/{os.getuid()}").glob(".mutter-Xwaylandauth.*"))
        if authorities:
            environment["DISPLAY"] = ":0"
            environment["XAUTHORITY"] = str(authorities[0])
    return environment


def capture(arguments, out: Path) -> None:
    work = out / "work"
    shutil.rmtree(work, ignore_errors=True)
    work.mkdir(parents=True)
    if not arguments.only:
        for old in out.glob("*.png"):
            old.unlink()
    world = given_world(arguments)
    if world:
        shutil.copytree(world, work / "world")
    shutil.rmtree(out / "world", ignore_errors=True)
    if arguments.addon:
        (work / "addons").mkdir()
        for addon in arguments.addon:
            shutil.copyfile(addon, work / "addons" / Path(addon).name)
    elif arguments.addons is not None:
        shutil.copytree(arguments.addons, work / "addons")
    else:
        build_pack(work)
    if world:
        play_addons(work / "world", work / "addons")
    build_mod(work, not arguments.addon)
    if arguments.mod_resources:
        shutil.unpack_archive(arguments.mod_resources, work / "mod", "zip")
    scene_file = work / "scenes.txt"
    if arguments.scene_file:
        shutil.copyfile(arguments.scene_file, scene_file)
    else:
        scene_file.write_text("\n".join(scenes.lines()))

    log = out / "gradle.log"
    command = ["./gradlew", f":{arguments.version}:runCapture", f"-PcaptureWork={work}",
               f"-PcaptureOut={out}", f"-PcaptureScenes={scene_file}", f"-PcaptureSeed={arguments.seed}",
               f"-PclientSlots={arguments.client_slots}", "-PwithoutMods=terralith", *arguments.gradle_arg]
    if arguments.only:
        command.append(f"-PcaptureOnly={arguments.only}")
    if arguments.bedrock_defaults:
        command.append("-PcaptureDefaults=true")
    if arguments.ungraded:
        command.append("-PcaptureUngraded=true")
    if world:
        command.append(f"-PcaptureWorld={work / 'world'}")
    print(f"capture: running {arguments.version}, Gradle output in {log}, game output in "
          f"versions/{arguments.version}/build/run/capture/output.log")
    with log.open("w") as written:
        result = subprocess.run(command, cwd=ROOT, env=display_environment(), stdout=written, stderr=subprocess.STDOUT)
    if world:
        shutil.copytree(work / "world", out / "world")
    if result.returncode != 0:
        reasons = [line for line in log.read_text().splitlines()
                   if "capture client failed" in line or "FAILURE" in line or "What went wrong" in line]
        sys.exit("capture: the run failed:\n" + "\n".join(reasons[:6]) + f"\nsee {log}")


def play_addons(world: Path, addons: Path) -> None:
    """The world's add-on list with every pack of the archives in `addons` on. A saved world takes no
    add-on it does not name, and asks the player first, which a capture has nobody to answer."""
    packs = {}
    for archive in sorted(addons.glob("*.mcaddon")):
        with zipfile.ZipFile(archive) as opened:
            for entry in opened.namelist():
                if entry.endswith("manifest.json"):
                    header = lenient_text(opened.read(entry).decode("utf-8"))["header"]
                    packs[header["uuid"]] = header.get("name", "")
    if not packs:
        return
    listed = world / "data" / "mcaddon-addons.json"
    current = json.loads(listed.read_text()) if listed.exists() else {"format": 1, "bedrock_for_vanilla": False}
    kept = [entry for entry in current.get("addons", []) if entry["uuid"] not in packs]
    current["addons"] = kept + [{"uuid": uuid, "name": name, "on": True} for uuid, name in packs.items()]
    listed.parent.mkdir(parents=True, exist_ok=True)
    listed.write_text(json.dumps(current, indent=2))


def given_world(arguments) -> Path | None:
    """The saved world to take the pictures in: `--world`, else the one the `--against` capture kept."""
    if arguments.world:
        return Path(arguments.world)
    if arguments.against and (Path(arguments.against) / "world" / "level.dat").exists():
        return Path(arguments.against) / "world"
    return None


def references(arguments) -> Path | None:
    if arguments.references:
        return Path(arguments.references)
    if not arguments.fetch_references:
        return None
    REFERENCE_CACHE.mkdir(parents=True, exist_ok=True)
    ignore = REFERENCE_CACHE.parent / ".gitignore"
    if not ignore.exists():
        ignore.write_text("*\n")
    for name in sorted({reference.wiki for reference in REFERENCES.values()}):
        target = REFERENCE_CACHE / name
        if target.exists():
            continue
        request = urllib.request.Request(f"https://minecraft.wiki/w/Special:FilePath/{name}",
                                         headers={"User-Agent": "bedbug-capture/1.0"})
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                target.write_bytes(response.read())
        except OSError as failure:
            print(f"capture: could not fetch {name}: {failure}")
    return REFERENCE_CACHE


def report(arguments, out: Path) -> int:
    pictures = sorted(out.glob("*.png"))
    if not pictures:
        sys.exit(f"capture: no pictures in {out}")
    means = {picture.name: Means.of(picture) for picture in pictures}
    header = ["picture", "all", "top", "mid", "low"]
    text = "Mean R/G/B of the whole frame and of its top 30, middle 30 to 65 and low 65 to 100 percent of rows.\n\n"
    text += table(header, [[name[:-4]] + value.row() for name, value in means.items()])

    reference_directory = references(arguments)
    if reference_directory:
        found = {tag: reference.find(reference_directory) for tag, reference in sorted(REFERENCES.items())}
        found = {tag: Means.of(path) for tag, path in found.items() if path}
        names = {tag: REFERENCES[tag].find(reference_directory).name for tag in found}
        text += "\n## Bedrock pictures\n\nEach scene B is framed to match the picture of its tag.\n\n"
        text += table(["tag", "Bedrock picture", "all", "top", "mid", "low"],
                      [[tag, names[tag]] + value.row() for tag, value in found.items()])
        rows = [[name[:-4], names[name[:2]]] + value.moves(found[name[:2]])
                for name, value in means.items() if name[:2] in found and "-B" in name]
        text += ("\n## Scene B against its Bedrock picture\n\nEach region's mean in the capture less the same "
                 "region's mean in the Bedrock picture.\n\n")
        text += table(["picture", "Bedrock picture", "all", "top", "mid", "low"], rows)
    (out / "means.md").write_text(text)
    print(text)

    flagged = 0
    if arguments.against:
        earlier = Path(arguments.against)
        shared = [name for name in means if (earlier / name).exists()]
        moved = sorted(((means[name].largest_move(Means.of(earlier / name)), name) for name in shared), reverse=True)
        rows = []
        for largest, name in moved:
            mark = "MOVED" if largest > arguments.threshold else ""
            if mark and name.startswith(TWO_LOOKS) and largest <= TWO_LOOKS_SPREAD:
                mark = "two looks"
            flagged += mark == "MOVED"
            rows.append([name[:-4], str(largest), mark] + means[name].moves(Means.of(earlier / name)))
        comparison = (f"Change from {earlier}, largest channel move first; MOVED is over {arguments.threshold}, and "
                      f"two looks is a picture known to come out one of two ways, within {TWO_LOOKS_SPREAD}.\n\n")
        comparison += table(["picture", "largest", "", "all", "top", "mid", "low"], rows)
        missing = sorted(set(path.name for path in earlier.glob("*.png")) - set(means))
        added = sorted(set(means) - set(path.name for path in earlier.glob("*.png")))
        if missing:
            comparison += "\nOnly in the earlier capture: " + ", ".join(missing) + "\n"
        if added:
            comparison += "\nOnly in this capture: " + ", ".join(added) + "\n"
        (out / "against.md").write_text(comparison)
        print(comparison)
        print(f"capture: {flagged} of {len(shared)} pictures moved more than {arguments.threshold}")
    print(f"capture: {len(pictures)} pictures in {out}; look at every one before tagging a rendering release")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0],
                                     formatter_class=argparse.RawDescriptionHelpFormatter, epilog=__doc__)
    parser.add_argument("--version", default="26.2", help="the Minecraft version to capture (default 26.2)")
    parser.add_argument("--only", help="scene tags to capture, comma separated, such as 02,09")
    parser.add_argument("--out", type=Path, help="where the pictures go (default build/capture/<version>)")
    parser.add_argument("--against", help="an earlier capture directory to compare with")
    parser.add_argument("--threshold", type=int, default=3,
                        help="a channel move that is flagged (default 3, the noise between two captures)")
    parser.add_argument("--references", help="a directory holding the Bedrock pictures, by their wiki file name or as "
                        "<nn>-<feature>-bedrock.<ext>")
    parser.add_argument("--fetch-references", action="store_true", help="download the Bedrock pictures")
    parser.add_argument("--seed", default="12345", help="the world seed (default 12345)")
    parser.add_argument("--scene-file", type=Path, help="a scene file to photograph in place of scenes.py's "
                        "(bedrock_pair.py writes one from pairs.py)")
    parser.add_argument("--addon", action="append", default=[], help="an add-on to photograph in place of the "
                        "test pack and Mojang's files; repeatable")
    parser.add_argument("--world", help="a world an earlier capture kept (default: the --against capture's, "
                        "else a new one, kept as world/ beside the pictures)")
    parser.add_argument("--addons", type=Path, help="a directory of add-ons to install in place of the capture pack; "
                        "an empty one shows a game with no add-on")
    parser.add_argument("--mod-resources", type=Path, help="a resource pack zip whose assets the capture mod carries, "
                        "such as labPBR maps")
    parser.add_argument("--bedrock-defaults", action="store_true", help="agree to Mojang's downloads first, so the "
                        "frames show Bedrock's own visuals and block materials, which the build staged, as a player has them")
    parser.add_argument("--ungraded", action="store_true", help="also write each frame as the colour grade reads "
                        "it, beside its picture as <picture>.ungraded, for tools/capture/ungraded.py")
    parser.add_argument("--client-slots", default="3", help="cpu-lock minecraft-client slots (default 3)")
    parser.add_argument("--gradle-arg", action="append", default=[],
                        help="a further argument for the Gradle run, such as -PirisJar=<jar>; may repeat")
    parser.add_argument("--measure-only", action="store_true", help="measure the pictures already there")
    arguments = parser.parse_args()

    out = (arguments.out or ROOT / "build" / "capture" / arguments.version).resolve()
    if not arguments.measure_only:
        if not SAMPLES.is_dir() and not arguments.addon:
            sys.exit(f"capture: {SAMPLES} is missing; run bash tools/census/fetch.sh first")
        if not (ROOT / "versions" / arguments.version).is_dir():
            sys.exit(f"capture: no version {arguments.version}")
        out.mkdir(parents=True, exist_ok=True)
        capture(arguments, out)
    return report(arguments, out)


if __name__ == "__main__":
    sys.exit(main())
