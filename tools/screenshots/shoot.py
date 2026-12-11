#!/usr/bin/env python3
"""Takes every picture of the README and the Modrinth gallery from a fresh run.

    python3 tools/screenshots/shoot.py                 # game, pairs, tour and compose
    python3 tools/screenshots/shoot.py game            # the showcase and the screens only
    python3 tools/screenshots/shoot.py pairs           # the Java half of the Bedrock pairs only
    python3 tools/screenshots/shoot.py tour            # one scene of the Vibrant Visuals Tour only
    python3 tools/screenshots/shoot.py compose         # the JPEG files from the pictures already taken
    python3 tools/screenshots/shoot.py compose --docs  # and copy them into docs/images/

`game` runs `ScreenshotsClientGameTest` through `runCapture`: it photographs the download screens,
drops the Bedbug Showcase add-on (`tools/showcase`) onto the Add-Ons screen and installs it, opens a
world with Bedrock's own visuals and block materials drawn through the Bedbug Vibrant shader pack, and
photographs the showcase's mobs, particles, camera preset, biome and colour grade, the Add-Ons and
pack settings screens, the test add-on's compatibility report, the showcase's form, an NPC dialogue,
the add-ons' creative tab, Bedrock's paper doll and a dedicated server's Add-Ons screen. The build
copies Mojang's files out of `scratchpad/bedrock/bedrock-samples` into the client's cache, so
`bash tools/census/fetch.sh` comes first.

`pairs` takes Bedbug's half of the Bedrock pairs `PAIRS` names through `bedrock_pair.py java`, in a
game holding no add-on with Bedrock's own files in use, as a player with Vibrant Visuals has it. The
Bedrock half is the latest `scratchpad/pairs/<date>/bedrock/` holding every picture asked for, or
`--bedrock <dir>`; `bedrock_pair.py` describes how those are taken.

`tour` builds the Vibrant Visuals Tour (`tools/vvtour`) and photographs its `TOUR` scene through
`capture.py --addon`, with Bedrock's own files in use.

`compose` writes `build/screenshots/images/`: each picture as a JPEG of at most `MAX_BYTES`, each
pair as one 16:9 picture, the left half of Bedrock's frame beside the right half of Bedbug's, labelled,
and the showcase's colour grade the same way, off on the left and on on the right.
Both editions frame a pair the same way, so the halves meet in one view. These are the only Bedrock
pictures the repository may hold, under `docs/images/` alone.

It needs Pillow, a display, Iris among the companion mods and a `minecraft-client` slot.
"""

from __future__ import annotations

import argparse
import io
import json
import shutil
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT / "tools" / "capture"))

from bedrock_pair import matched  # noqa: E402
from capture import display_environment  # noqa: E402

TEST_CLASS = "at.ioexception.mcaddon.clientgametest.ScreenshotsClientGameTest"
OUT = ROOT / "build" / "screenshots"
SIZE = (1280, 720)
MAX_BYTES = 400_000

# The scene of the Vibrant Visuals Tour (`tools/vvtour`) the gallery shows.
TOUR = "lagoon"

# The game's pictures, by the name the client game test saves them under.
GAME = ("hero", "mobs", "particles", "camera-preset", "biome", "install-card", "addons-screen", "pack-settings",
        "compatibility", "form", "dialogue", "items", "paper-doll", "server-addons", "download-consent",
        "download-progress", "tour")


@dataclass(frozen=True)
class Pair:
    """A Bedrock pair shown side by side: its `pairs.py` name and the picture's file name."""
    scene: str
    picture: str

    @property
    def tag(self) -> str:
        return self.scene.split("-")[0]


PAIRS = (Pair("03-sky-sunset", "vv-sunset"), Pair("04b-forest-fog-high", "vv-forest"),
         Pair("06n-water-inside-neutral", "vv-water"), Pair("13-materials", "vv-materials"),
         Pair("14-reflections", "vv-reflections"), Pair("17-sunrise", "vv-sunrise"))


def run(command: list[str], log: Path, environment: dict[str, str] | None = None) -> None:
    print(f"screenshots: {' '.join(command[:3])} ..., output in {log}")
    with log.open("w") as written:
        result = subprocess.run(command, cwd=ROOT, env=environment, stdout=written, stderr=subprocess.STDOUT)
    if result.returncode != 0:
        reasons = [line for line in log.read_text().splitlines()
                   if "failed" in line or "FAILURE" in line or "What went wrong" in line or "Error" in line]
        sys.exit("screenshots: the run failed:\n" + "\n".join(reasons[:8]) + f"\nsee {log}")


def game(arguments) -> None:
    work = OUT / "work"
    shutil.rmtree(work, ignore_errors=True)
    (work / "addons").mkdir(parents=True)
    mod = work / "mod"
    mod.mkdir()
    (mod / "fabric.mod.json").write_text(json.dumps({
        "schemaVersion": 1, "id": "mcaddon-screenshots", "version": "1.0.0", "name": "README screenshots",
        "environment": "client", "depends": {"mcaddon-gametest": "*"},
        "entrypoints": {"fabric-client-gametest": [TEST_CLASS]}}, indent=2))
    showcase = work / "drop" / "bedbug-showcase.mcaddon"
    for builder, archive in ((ROOT / "tools" / "showcase" / "build.py", showcase),
                             (ROOT / "tools" / "testpack" / "build.py", work / "addons" / "test-addon.mcaddon")):
        run([sys.executable, str(builder), "--out", str(archive)], work / f"{builder.parent.name}.log")
    raw = OUT / "raw"
    raw.mkdir(parents=True, exist_ok=True)
    run(["./gradlew", f":{arguments.version}:runCapture", f"-PcaptureWork={work}",
         "-PcaptureTest=ScreenshotsClientGameTest", f"-PcaptureOut={raw}", f"-PcaptureDrop={showcase}",
         f"-PcaptureSeed={arguments.seed}", f"-PclientSlots={arguments.client_slots}", "-PwithoutMods=terralith"],
        OUT / "gradle-game.log", display_environment())


def pairs(arguments) -> None:
    """Bedbug's half of the pairs, in a game holding no add-on and Bedrock's own files, as a player has it."""
    empty = OUT / "no-addons"
    empty.mkdir(parents=True, exist_ok=True)
    tags = ",".join(pair.tag for pair in PAIRS)
    command = [sys.executable, str(ROOT / "tools" / "capture" / "bedrock_pair.py"), "java", "--only", tags,
               "--version", arguments.version, "--out", str(OUT / "pairs"), "--addons", str(empty),
               "--bedrock-defaults"]
    run(command, OUT / "pairs.log")


def tour(arguments) -> None:
    """The Vibrant Visuals Tour's `TOUR` scene, through its own capture scene file."""
    archive, scenes = OUT / "tour" / "bedbug-vibrant-visuals-tour.mcaddon", OUT / "tour" / "scenes.txt"
    run([sys.executable, str(ROOT / "tools" / "vvtour" / "build.py"), "--out", str(archive),
         "--capture-scenes", str(scenes)], OUT / "tour-build.log")
    tag = next(line.split()[1] for line in scenes.read_text().splitlines() if line.split()[2:] == [TOUR])
    run([sys.executable, str(ROOT / "tools" / "capture" / "capture.py"), "--version", arguments.version,
         "--addon", str(archive), "--scene-file", str(scenes), "--only", tag, "--bedrock-defaults",
         "--out", str(OUT / "tour" / "pictures")], OUT / "tour.log")
    shutil.copyfile(OUT / "tour" / "pictures" / f"{tag}-{TOUR}.png", OUT / "raw" / "tour.png")


def bedrock_pictures(arguments) -> Path:
    if arguments.bedrock:
        return Path(arguments.bedrock)
    dated = sorted((ROOT / "scratchpad" / "pairs").glob("*/bedrock"), reverse=True)
    for folder in dated:
        if all((folder / f"{pair.scene}.png").exists() for pair in PAIRS):
            return folder
    sys.exit("screenshots: no scratchpad/pairs/<date>/bedrock/ holds every pair; take them with bedrock_pair.py")


def label(image: Image.Image, text: str, right: bool) -> None:
    """The text on a dark rounded box in a bottom corner, the same height whatever letters it holds."""
    font = ImageFont.load_default(size=26)
    draw = ImageDraw.Draw(image, "RGBA")
    width = draw.textlength(text, font=font)
    ascent, descent = font.getmetrics()
    margin, padding = 16, 10
    box_width, box_height = width + 2 * padding, ascent + descent + 2 * padding
    x = image.width - margin - box_width if right else margin
    y = image.height - margin - box_height
    draw.rounded_rectangle((x, y, x + box_width, y + box_height), radius=8, fill=(0, 0, 0, 170))
    draw.text((x + padding, y + padding), text, font=font, fill="white")


def split(left: Path, right: Path, labels: tuple[str, str]) -> Image.Image:
    """The left half of one frame beside the right half of the other, meeting in the middle of one view.
    Each frame is cut to 16:9 about its middle first, as Bedrock's window is not that shape."""
    both = matched(Image.open(right).convert("RGB"), SIZE)
    middle = SIZE[0] // 2
    both.paste(matched(Image.open(left).convert("RGB"), SIZE).crop((0, 0, middle, SIZE[1])), (0, 0))
    ImageDraw.Draw(both).rectangle((middle - 1, 0, middle, SIZE[1]), fill="white")
    label(both, labels[0], right=False)
    label(both, labels[1], right=True)
    return both


def save_jpeg(image: Image.Image, target: Path) -> None:
    """The picture at the highest quality that keeps it under `MAX_BYTES`."""
    image = image.convert("RGB")
    if image.size != SIZE:
        image = image.resize(SIZE, Image.Resampling.LANCZOS)
    for quality in range(92, 50, -4):
        buffer = io.BytesIO()
        image.save(buffer, "JPEG", quality=quality, optimize=True, progressive=True)
        if buffer.tell() <= MAX_BYTES:
            break
    target.write_bytes(buffer.getvalue())
    print(f"screenshots: {target} ({buffer.tell() // 1000} KB, quality {quality})")


def compose(arguments) -> None:
    images = OUT / "images"
    shutil.rmtree(images, ignore_errors=True)
    images.mkdir(parents=True)
    missing = []
    for name in GAME:
        picture = OUT / "raw" / f"{name}.png"
        if picture.exists():
            save_jpeg(Image.open(picture), images / f"{name}.jpg")
        else:
            missing.append(picture)
    grading = [OUT / "raw" / f"grading-{state}.png" for state in ("off", "on")]
    if all(picture.exists() for picture in grading):
        save_jpeg(split(*grading, ("Colour grading off", "Colour grading on")), images / "colour-grading.jpg")
    else:
        missing += [picture for picture in grading if not picture.exists()]
    bedrock = bedrock_pictures(arguments)
    for pair in PAIRS:
        java = OUT / "pairs" / "java" / f"{pair.scene}.png"
        if java.exists():
            save_jpeg(split(bedrock / f"{pair.scene}.png", java, ("Bedrock", "Java + Bedbug")),
                      images / f"{pair.picture}.jpg")
        else:
            missing.append(java)
    if missing:
        print("screenshots: not taken yet: " + ", ".join(str(path.relative_to(ROOT)) for path in missing))
    if arguments.docs:
        target = ROOT / "docs" / "images"
        target.mkdir(parents=True, exist_ok=True)
        for picture in sorted(images.glob("*.jpg")):
            shutil.copyfile(picture, target / picture.name)
        print(f"screenshots: copied {len(list(images.glob('*.jpg')))} pictures into docs/images/")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0],
                                     formatter_class=argparse.RawDescriptionHelpFormatter, epilog=__doc__)
    parser.add_argument("step", nargs="?", default="all", choices=("all", "game", "pairs", "tour", "compose"))
    parser.add_argument("--version", default="26.2", help="the Minecraft version to photograph (default 26.2)")
    parser.add_argument("--seed", default="bedbug", help="the seed of the showcase's world (default bedbug)")
    parser.add_argument("--bedrock", help="the folder of Bedrock's pair pictures (default the latest "
                        "scratchpad/pairs/<date>/bedrock/ holding them all)")
    parser.add_argument("--client-slots", default="3", help="cpu-lock minecraft-client slots (default 3)")
    parser.add_argument("--docs", action="store_true", help="copy the composed pictures into docs/images/")
    arguments = parser.parse_args()
    OUT.mkdir(parents=True, exist_ok=True)
    if arguments.step in ("all", "game"):
        game(arguments)
    if arguments.step in ("all", "pairs"):
        pairs(arguments)
    if arguments.step in ("all", "tour"):
        tour(arguments)
    if arguments.step in ("all", "compose"):
        compose(arguments)
    return 0


if __name__ == "__main__":
    sys.exit(main())
