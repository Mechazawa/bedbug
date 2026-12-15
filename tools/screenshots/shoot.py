#!/usr/bin/env python3
"""Takes every picture of the README and the Modrinth gallery from a fresh run.

    python3 tools/screenshots/shoot.py                 # game, pairs and compose
    python3 tools/screenshots/shoot.py game            # the showcase, the tour and the screens only
    python3 tools/screenshots/shoot.py pairs           # the Java half of the Bedrock pairs only
    python3 tools/screenshots/shoot.py compose         # the JPEG files from the pictures already taken
    python3 tools/screenshots/shoot.py compose --docs  # and copy them into docs/images/

`game` runs `ScreenshotsClientGameTest` through `runCapture`, with the Vibrant Visuals Tour
(`tools/vvtour`) installed: it says yes to Mojang's downloads, drops the Bedbug Showcase add-on
(`tools/showcase`) onto the Add-Ons screen and installs it, opens a world drawn with Bedrock's own
visuals and block materials through the Bedbug Vibrant shader pack, and photographs the showcase's
picnic, camera preset, biome and colour grade, the Add-Ons, pack settings, download and
dialogue screens, the showcase's form, the add-ons' creative tab, the tour's light
shafts scene and menu, and a room lit by candles under Point Lights and Point Lights+. `--only`
names the groups of pictures to take (`scenes`, `screens`, `downloads`, `items`, `meadow`, `tour`,
`point-lights`). The build copies Mojang's files out of
`scratchpad/bedrock/bedrock-samples` into the client's cache, so `bash tools/census/fetch.sh` comes
first.

`pairs` takes Bedbug's half of the Bedrock pairs `PAIRS` names through `bedrock_pair.py java`, in a
game holding no add-on with Bedrock's own files in use, as a player with Vibrant Visuals has it. The
Bedrock half is the latest `scratchpad/pairs/<date>/bedrock/` holding every picture asked for, or
`--bedrock <dir>`; `bedrock_pair.py` describes how those are taken.

`compose` writes `build/screenshots/images/`: each picture as a JPEG of at most `MAX_BYTES`, and three
kinds of picture as two whole frames side by side, labelled: each pair (Bedrock on the left), the
showcase's colour grade (off on the left), the player's view beside the showcase's camera preset,
the tour's scene beside its menu, and the candlelit room under Point Lights beside it under Point
Lights+. Both editions frame a
pair the same way. The pair pictures are the only Bedrock pictures the repository may hold, under
`docs/images/` alone.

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
# One frame of a side-by-side picture; two make a picture 1924 by 540.
HALF = (960, 540)
MAX_BYTES = 400_000

# The game's pictures shown alone, by the name the client game test saves them under.
GAME = ("hero", "mobs", "biome", "install-card", "addons-screen", "pack-settings", "form", "dialogue",
        "items", "download-consent", "download-progress")


@dataclass(frozen=True)
class Pair:
    """Two frames shown side by side: the left and right pictures, their labels, and the picture's name."""
    left: Path
    right: Path
    labels: tuple[str, str]
    picture: str
    # The part of each 1280 by 720 frame shown, 16:9 itself, which brings a small subject closer.
    crop: tuple[int, int, int, int] = (0, 0, 1280, 720)


# The Bedrock pairs shown, by their `pairs.py` name, with the part of the frame shown: scenes built by
# their own setup lines, so the two editions hold the same things.
PAIRS = {"06n-water-inside-neutral": ("vv-water", (0, 0, 1280, 720)),
         "13-materials": ("vv-materials", (0, 0, 1280, 720)),
         "14-reflections": ("vv-reflections", (0, 0, 1280, 720))}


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
                             (ROOT / "tools" / "vvtour" / "build.py",
                              work / "addons" / "bedbug-vibrant-visuals-tour.mcaddon")):
        run([sys.executable, str(builder), "--out", str(archive)], work / f"{builder.parent.name}.log")
    raw = OUT / "raw"
    raw.mkdir(parents=True, exist_ok=True)
    run(["./gradlew", f":{arguments.version}:runCapture", f"-PcaptureWork={work}",
         "-PcaptureTest=ScreenshotsClientGameTest", f"-PcaptureOut={raw}", f"-PcaptureDrop={showcase}",
         f"-PcaptureSeed={arguments.seed}", f"-PclientSlots={arguments.client_slots}", "-PwithoutMods=terralith",
         *([f"-PcaptureOnly={arguments.only}"] if arguments.only else [])],
        OUT / "gradle-game.log", display_environment())


def pairs(arguments) -> None:
    """Bedbug's half of the pairs, in a game holding no add-on and Bedrock's own files, as a player has it."""
    empty = OUT / "no-addons"
    empty.mkdir(parents=True, exist_ok=True)
    tags = ",".join(scene.split("-")[0] for scene in PAIRS)
    command = [sys.executable, str(ROOT / "tools" / "capture" / "bedrock_pair.py"), "java", "--only", tags,
               "--version", arguments.version, "--out", str(OUT / "pairs"), "--addons", str(empty),
               "--bedrock-defaults"]
    run(command, OUT / "pairs.log")


def checkouts() -> list[Path]:
    """This checkout and the main one, which a worktree shares its scratchpad with."""
    found = [ROOT]
    common = subprocess.run(["git", "rev-parse", "--path-format=absolute", "--git-common-dir"], cwd=ROOT,
                            capture_output=True, text=True)
    if common.returncode == 0:
        main = Path(common.stdout.strip()).parent
        if main != ROOT:
            found.append(main)
    return found


def bedrock_pictures(arguments) -> Path:
    if arguments.bedrock:
        return Path(arguments.bedrock)
    complete = [folder for checkout in checkouts()
                for folder in (checkout / "scratchpad" / "pairs").glob("*/bedrock")
                if all((folder / f"{scene}.png").exists() for scene in PAIRS)]
    if not complete:
        sys.exit("screenshots: no scratchpad/pairs/<date>/bedrock/ holds every pair; take them with bedrock_pair.py")
    return max(complete, key=lambda folder: min((folder / f"{scene}.png").stat().st_mtime for scene in PAIRS))


def label(image: Image.Image, text: str, left: int) -> None:
    """The text on a dark rounded box in the bottom left corner of the frame starting at `left`."""
    font = ImageFont.load_default(size=24)
    draw = ImageDraw.Draw(image, "RGBA")
    width = draw.textlength(text, font=font)
    ascent, descent = font.getmetrics()
    margin, padding = 14, 9
    box_width, box_height = width + 2 * padding, ascent + descent + 2 * padding
    x, y = left + margin, image.height - margin - box_height
    draw.rounded_rectangle((x, y, x + box_width, y + box_height), radius=8, fill=(0, 0, 0, 170))
    draw.text((x + padding, y + padding), text, font=font, fill="white")


def side_by_side(pair: Pair) -> Image.Image:
    """Both whole frames, each cut to 16:9 about its middle, as Bedrock's window is not that shape."""
    both = Image.new("RGB", (2 * HALF[0] + 4, HALF[1]), "white")
    for index, (picture, text) in enumerate(zip((pair.left, pair.right), pair.labels)):
        left = index * (HALF[0] + 4)
        frame = matched(Image.open(picture).convert("RGB"), SIZE).crop(pair.crop)
        both.paste(frame.resize(HALF, Image.Resampling.LANCZOS), (left, 0))
        label(both, text, left)
    return both


def save_jpeg(image: Image.Image, target: Path) -> None:
    """The picture at the highest quality that keeps it under `MAX_BYTES`."""
    image = image.convert("RGB")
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
    raw = OUT / "raw"
    missing = []
    for name in GAME:
        picture = raw / f"{name}.png"
        if picture.exists():
            save_jpeg(matched(Image.open(picture).convert("RGB"), SIZE), images / f"{name}.jpg")
        else:
            missing.append(picture)
    bedrock = bedrock_pictures(arguments)
    doubles = [Pair(bedrock / f"{scene}.png", OUT / "pairs" / "java" / f"{scene}.png", ("Bedrock", "Java + Bedbug"),
                    picture, crop) for scene, (picture, crop) in PAIRS.items()]
    doubles.append(Pair(raw / "grading-off.png", raw / "grading-on.png", ("Colour grading off", "Colour grading on"),
                        "colour-grading"))
    doubles.append(Pair(raw / "camera-own.png", raw / "camera-preset.png", ("Your own view", "The add-on's camera"),
                        "camera-preset"))
    doubles.append(Pair(raw / "tour-scene.png", raw / "tour-menu.png", ("A tour stage: light shafts", "The tour's menu"),
                        "tour"))
    doubles.append(Pair(raw / "point-lights.png", raw / "point-lights-plus.png", ("Point Lights", "Point Lights+"),
                        "point-lights-plus"))
    for pair in doubles:
        absent = [picture for picture in (pair.left, pair.right) if not picture.exists()]
        if absent:
            missing += absent
        else:
            save_jpeg(side_by_side(pair), images / f"{pair.picture}.jpg")
    if missing:
        print("screenshots: not taken yet: " + ", ".join(str(path) for path in missing))
    if arguments.docs:
        target = ROOT / "docs" / "images"
        target.mkdir(parents=True, exist_ok=True)
        for picture in sorted(images.glob("*.jpg")):
            shutil.copyfile(picture, target / picture.name)
        print(f"screenshots: copied {len(list(images.glob('*.jpg')))} pictures into docs/images/")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0],
                                     formatter_class=argparse.RawDescriptionHelpFormatter, epilog=__doc__)
    parser.add_argument("step", nargs="?", default="all", choices=("all", "game", "pairs", "compose"))
    parser.add_argument("--version", default="26.2", help="the Minecraft version to photograph (default 26.2)")
    parser.add_argument("--seed", default="bedbug", help="the seed of the showcase's world (default bedbug)")
    parser.add_argument("--bedrock", help="the folder of Bedrock's pair pictures (default the latest "
                        "scratchpad/pairs/<date>/bedrock/ holding them all)")
    parser.add_argument("--client-slots", default="3", help="cpu-lock minecraft-client slots (default 3)")
    parser.add_argument("--only", help="the groups of game pictures to take, comma separated (default all)")
    parser.add_argument("--docs", action="store_true", help="copy the composed pictures into docs/images/")
    arguments = parser.parse_args()
    OUT.mkdir(parents=True, exist_ok=True)
    if arguments.step in ("all", "game"):
        game(arguments)
    if arguments.step in ("all", "pairs"):
        pairs(arguments)
    if arguments.step in ("all", "compose"):
        compose(arguments)
    return 0


if __name__ == "__main__":
    sys.exit(main())
