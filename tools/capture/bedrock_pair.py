#!/usr/bin/env python3
"""Photographs the same scenes in Bedrock with Vibrant Visuals and in Java with Bedbug, side by side.

`capture.py` compares Bedbug's frames with Minecraft Wiki pictures of Bedrock, which never show the
same place, time or camera. This takes both pictures of one place instead: the scenes in `pairs.py`
stand at fixed coordinates in a world made from one seed, and both editions shape their land from
the seed the same way.

    python3 tools/capture/bedrock_pair.py java                # Bedbug's half, through capture.py
    python3 tools/capture/bedrock_pair.py prepare             # Bedrock's world and options.txt
    ~/Games/bedrock/BedrockOnLinux-3.0.0-x86_64.AppImage play --hidden &
    ~/Games/bedrock/BedrockOnLinux-3.0.0-x86_64.AppImage inject --wait ~/.local/share/bedrock-mcp/bedrock_mcp.dll
    python3 tools/capture/bedrock_pair.py shoot               # opens the newest world, then shoots
    ~/Games/bedrock/BedrockOnLinux-3.0.0-x86_64.AppImage instances close <id from instances list>
    python3 tools/capture/bedrock_pair.py restore             # options.txt as it was
    python3 tools/capture/bedrock_pair.py compare             # means.md and the side by side pictures
    python3 tools/capture/bedrock_pair.py drive picture /tmp/now.png   # or: key <name>, chat <line>, click <x> <y>

Everything lands in `scratchpad/pairs/<date>/`: `java/` and `bedrock/` hold `<tag>-<label>.png`,
`side/` the two side by side (Java left), and `means.md` each region's mean in both and the
difference. Bedrock's pictures are Mojang's game output and stay in the scratchpad, which git
ignores.

The Bedrock half drives the owner's BedrockOnLinux install, whose launcher commands are run by hand
so each one is a command the owner allowed. `prepare` writes a world with the seed into the game's
`minecraftWorlds/` and sets Vibrant Visuals and the camera settings in `options.txt`, keeping the
original for `restore`. The game runs with its window off the screen (`play --hidden`), and
BedrockMCP (`~/.local/share/bedrock-mcp/bedrock_mcp.dll`) takes key presses without the window
having the focus and reads each picture from the Direct3D 12 back buffer. `shoot` opens the world
with `--menu`, saving `bedrock/menu-<n>.png` after each step, types each scene's commands into
the chat and takes its picture.

A pair naming an add-on of `pair_addons.py` is taken with that add-on installed in both halves. A
Bedrock run takes the pairs of one add-on or of none, so `prepare` and `shoot` take the plain pairs
unless `--only` names others: `prepare --only 22`, then `shoot --only 22`.
"""

from __future__ import annotations

import argparse
import base64
import datetime
import io
import json
import math
import shutil
import struct
import subprocess
import sys
import time
import urllib.request
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(HERE))

import pairs
from capture import Means, table
from pair_addons import PairAddon

BEDROCK_DATA = Path.home() / ".local" / "share" / "bedrock-on-linux"
# What opens the newest world from Bedrock 1.26.65's title screen in the hidden 1060 by 689 window:
# `title` brings the bare title screen up, then a click on Play and one on the first world card's
# name. Keys cannot do it: the tab order runs into the People panel.
MENU = "title,click:529:334,wait:2000,click:150:380"

# Regions of the 1060 by 689 window (left, top, right, bottom) that tell Bedrock 1.26.65's screens
# apart: the title screen's grey Social and Dressing Room buttons, the black message box of the
# "Do you want to exit Minecraft?" question that Escape opens there, and that question's Cancel.
TITLE_BUTTONS = ((900, 16, 1044, 52), (792, 568, 944, 608))
EXIT_MESSAGE = (340, 230, 720, 360)
EXIT_CANCEL = (528, 474)
# The chat's text field, just above the hotbar. The game takes typed text only once the field has been
# clicked; the strip is the bottom of the window, where the field opens and its text shows. The point
# is estimated from the window's shape and has not been checked against a running Bedrock.
CHAT_FIELD = (530, 635)
CHAT_STRIP = (0, 600, 1060, 689)
# The behaviour pack `prepare` puts in the pairs world: one function per pair, `pairs/<tag>`, and
# `pairs/rules` holding the game rules every run sets. Bedrock runs at most `functioncommandlimit`
# (10000) commands from one call, so a longer scene is cut into `pairs/<tag>_<n>` that it calls.
PACK_UUID = "6f3b1c52-2d8e-4c5f-9a44-1d0b7e5a9c31"
PACK_MODULE_UUID = "a2c7e9d4-5b61-4f08-8e3a-7c9d2b4f6e15"
FUNCTION_LINES = 9000
# The folder name prefix of an add-on pair's packs in the world, which `prepare` clears every time.
ADDON_PREFIX = "pairaddon_"
RULES = ("gamemode spectator", "gamerule dodaylightcycle false", "gamerule doweathercycle false",
         "gamerule domobspawning false", "gamerule randomtickspeed 0", "gamerule sendcommandfeedback false",
         "gamerule showcoordinates false")
MCP_DLL = Path.home() / ".local" / "share" / "bedrock-mcp" / "bedrock_mcp.dll"
WORLD_FOLDER = "bedbug-pairs"
# Bedrock places its trees anew in each world made from one seed, so every Bedrock picture is taken in
# one kept world, the way the Java half reuses its kept world.
KEPT_WORLD = ROOT / "scratchpad/pairs/bedrock-world"

# The settings every Bedrock run takes beside the Vibrant Visuals ones: no pause screen when the
# hidden window has no focus, no HUD, hand or view bobbing, and the render distance Java uses. With
# vsync on a hidden game draws one frame a second and its clouds drift at about a fifth of their rate
# (FINDINGS-RE 117.13), which the clock `shoot` records does not allow for.
BEDROCK_CAMERA = {"gfx_vsync": "0", "pause_menu_on_focus_lost": "0", "gfx_hidehud": "1", "gfx_hidehand": "1", "gfx_viewbobbing": "0",
                  "deferred_viewdistance": str(pairs.RENDER), "content_log_gui": "0"}


# Little endian NBT, as Bedrock's level.dat holds it: each tag is kept as (type, value) so a file
# read and written again comes out the same.
class Nbt:
    END, BYTE, SHORT, INT, LONG, FLOAT, DOUBLE, BYTES, STRING, LIST, COMPOUND, INTS, LONGS = range(13)
    SCALARS = {BYTE: "<b", SHORT: "<h", INT: "<i", LONG: "<q", FLOAT: "<f", DOUBLE: "<d"}
    ARRAYS = {BYTES: "<b", INTS: "<i", LONGS: "<q"}

    def __init__(self, data: bytes):
        self.data = data
        self.at = 0

    def take(self, layout: str):
        values = struct.unpack_from(layout, self.data, self.at)
        self.at += struct.calcsize(layout)
        return values[0]

    def payload(self, kind: int):
        if kind in self.SCALARS:
            return self.take(self.SCALARS[kind])
        if kind in self.ARRAYS:
            return [self.take(self.ARRAYS[kind]) for _ in range(self.take("<i"))]
        if kind == self.STRING:
            length = self.take("<H")
            self.at += length
            return self.data[self.at - length:self.at].decode("utf-8")
        if kind == self.LIST:
            element = self.take("<b")
            return element, [self.payload(element) for _ in range(self.take("<i"))]
        if kind == self.COMPOUND:
            entries = {}
            while (child := self.take("<b")) != self.END:
                name = self.payload(self.STRING)
                entries[name] = (child, self.payload(child))
            return entries
        raise ValueError(f"unknown NBT tag {kind}")

    @classmethod
    def read(cls, data: bytes) -> dict:
        reader = cls(data)
        kind = reader.take("<b")
        reader.payload(cls.STRING)
        root = reader.payload(kind)
        if not isinstance(root, dict):
            raise ValueError("the NBT root is no compound")
        return root

    @classmethod
    def encode(cls, kind: int, value) -> bytes:
        if kind in cls.SCALARS:
            return struct.pack(cls.SCALARS[kind], value)
        if kind in cls.ARRAYS:
            return struct.pack("<i", len(value)) + b"".join(struct.pack(cls.ARRAYS[kind], item) for item in value)
        if kind == cls.STRING:
            encoded = value.encode("utf-8")
            return struct.pack("<H", len(encoded)) + encoded
        if kind == cls.LIST:
            element, items = value
            return struct.pack("<bi", element, len(items)) + b"".join(cls.encode(element, item) for item in items)
        if kind == cls.COMPOUND:
            return b"".join(struct.pack("<b", child) + cls.encode(cls.STRING, name) + cls.encode(child, inner)
                            for name, (child, inner) in value.items()) + b"\x00"
        raise ValueError(f"unknown NBT tag {kind}")

    @classmethod
    def write(cls, root: dict) -> bytes:
        return struct.pack("<b", cls.COMPOUND) + cls.encode(cls.STRING, "") + cls.encode(cls.COMPOUND, root)


@dataclass(frozen=True)
class LevelDat:
    """A world's level.dat: the storage version and the NBT compound behind its eight byte header."""
    storage: int
    tags: dict

    @classmethod
    def read(cls, path: Path) -> LevelDat:
        raw = path.read_bytes()
        return cls(struct.unpack_from("<i", raw)[0], Nbt.read(raw[8:]))

    def write(self, path: Path, **changes: tuple) -> None:
        """Writes the file with `changes`, stamped as played now: the game lists worlds by `LastPlayed`, and
        `--menu` opens the first one."""
        body = Nbt.write({**self.tags, **changes, "LastPlayed": (Nbt.LONG, int(time.time()))})
        path.write_bytes(struct.pack("<ii", self.storage, len(body)) + body)


class BedrockMcp:
    """The MCP server BedrockMCP serves from inside the game, over streamable HTTP."""

    def __init__(self, port: int, token: str):
        self.url = f"http://127.0.0.1:{port}/mcp"
        self.token = token
        self.session = None
        self.sequence = 0

    @classmethod
    def from_config(cls) -> BedrockMcp:
        config = json.loads((MCP_DLL.parent / "config.json").read_text())
        return cls(config.get("port", 18080), config.get("auth_token", ""))

    def request(self, method: str, params: dict, timeout: float = 60):
        self.sequence += 1
        body = json.dumps({"jsonrpc": "2.0", "id": self.sequence, "method": method, "params": params}).encode()
        headers = {"Content-Type": "application/json", "Accept": "application/json, text/event-stream"}
        if self.token:
            headers["Authorization"] = "Bearer " + self.token
        if self.session:
            headers["Mcp-Session-Id"] = self.session
        with urllib.request.urlopen(urllib.request.Request(self.url, body, headers), timeout=timeout) as response:
            self.session = response.headers.get("Mcp-Session-Id") or self.session
            text = response.read().decode()
        # A streamed answer carries the JSON in its `data:` lines.
        if not text.lstrip().startswith("{"):
            text = "".join(line[5:] for line in text.splitlines() if line.startswith("data:"))
        answer = json.loads(text)
        if "error" in answer:
            raise RuntimeError(f"{method}: {answer['error']}")
        return answer["result"]

    def connect(self, deadline_seconds: float) -> None:
        stop = time.monotonic() + deadline_seconds
        while True:
            try:
                self.request("initialize", {"protocolVersion": "2025-03-26", "capabilities": {},
                                            "clientInfo": {"name": "bedbug-pairs", "version": "1"}}, timeout=5)
                return
            except OSError:
                if time.monotonic() > stop:
                    raise
                time.sleep(2)

    def call(self, tool: str, **arguments) -> dict:
        result = self.request("tools/call", {"name": tool, "arguments": arguments})
        if result.get("isError"):
            raise RuntimeError(f"{tool}: {result['content']}")
        return result

    def chat(self, line: str) -> None:
        """Opens the chat, clears the key that opened it from the field, types the line and sends it.

        A command closes the chat screen once it runs; a plain message, and a command that fails, leave it
        open. The pauses are long enough for a game sharing the GPU with another: shorter ones lost a line's
        last key and ran the next line into it.
        """
        closed = self.picture(1060, 689)
        self.key("chat")
        time.sleep(2)
        self.click(*CHAT_FIELD)
        time.sleep(1)
        opened = self.picture(1060, 689)
        if not strip_changed(closed, opened):
            sys.exit(f"pairs: the chat did not open for {line!r}; see drive picture")
        self.key("backspace")
        time.sleep(0.3)
        self.key("backspace")
        time.sleep(0.3)
        self.call("type", text=line, method="post")
        time.sleep(1.5)
        if not strip_changed(opened, self.picture(1060, 689)):
            sys.exit(f"pairs: the chat field took none of {line!r}; the text never arrived")
        self.key("enter")
        time.sleep(2.5)

    def key(self, name: str) -> None:
        self.call("key", key=name, method="post")

    def click(self, x: float, y: float) -> None:
        """A left click at the window's (x, y). The game reads mouse buttons only when they are fed."""
        self.call("move", x=x, y=y, method="feed")
        time.sleep(0.3)
        self.call("click", button="left", action="click", method="feed")

    def picture(self, width: int, height: int) -> Image.Image:
        content = self.call("screenshot", width=width, height=height)["content"]
        data = next(part["data"] for part in content if part["type"] == "image")
        return Image.open(io.BytesIO(base64.b64decode(data))).convert("RGB")


@dataclass(frozen=True)
class BedrockInstall:
    """The game folder of the owner's Bedrock: options.txt and minecraftWorlds/."""
    root: Path

    @classmethod
    def find(cls) -> BedrockInstall:
        users = BEDROCK_DATA / "compatdata" / "pfx" / "drive_c" / "users" / "steamuser" / "AppData" / "Roaming" / \
            "Minecraft Bedrock" / "Users"
        found = [path.parent.parent for path in users.glob("*/games/com.mojang/minecraftpe/options.txt")]
        if not found:
            sys.exit(f"pairs: no Bedrock options.txt under {users}")
        return cls(found[0])

    @property
    def options(self) -> Path:
        return self.root / "minecraftpe" / "options.txt"

    @property
    def worlds(self) -> Path:
        return self.root / "minecraftWorlds"

    def set_options(self, settings: dict[str, str]) -> None:
        lines = self.options.read_text().splitlines()
        written = {line.split(":", 1)[0] for line in lines}
        lines = [f"{key}:{settings[key]}" if key in settings else line
                 for line in lines for key in [line.split(":", 1)[0]]]
        lines += [f"{key}:{value}" for key, value in settings.items() if key not in written]
        self.options.write_text("\n".join(lines) + "\n")

    def copy_world(self, kept: Path) -> Path:
        """The kept world put in place, listed first, its land and trees as they were, with today's pair
        functions."""
        folder = self.worlds / WORLD_FOLDER
        shutil.rmtree(folder, ignore_errors=True)
        shutil.copytree(kept, folder)
        LevelDat.read(folder / "level.dat").write(folder / "level.dat")
        shutil.rmtree(folder / "behavior_packs" / "bedbug_pairs", ignore_errors=True)
        write_pack(folder)
        return folder

    def keep_world(self, kept: Path) -> None:
        if not (kept / "level.dat").exists():
            shutil.copytree(self.worlds / WORLD_FOLDER, kept, dirs_exist_ok=True)

    def write_world(self, seed: str) -> Path:
        """A world with the seed, in creative with cheats, listed first, its land made as it is visited.

        Its level.dat starts from another world's, which carries every field this Bedrock version expects.
        """
        template = next((path for path in sorted(self.worlds.glob("*/level.dat"))
                         if path.parent.name != WORLD_FOLDER), None)
        if template is None:
            sys.exit(f"pairs: no world in {self.worlds} to take a level.dat from; make one in the game first")
        folder = self.worlds / WORLD_FOLDER
        shutil.rmtree(folder, ignore_errors=True)
        (folder / "db").mkdir(parents=True)
        source = LevelDat.read(template)
        level = dict(source.tags)
        name = f"Bedbug pairs {seed}"
        level.update({"RandomSeed": (Nbt.LONG, int(seed)), "LevelName": (Nbt.STRING, name),
                      "GameType": (Nbt.INT, 1), "commandsEnabled": (Nbt.BYTE, 1), "hasBeenLoadedInCreative": (Nbt.BYTE, 1),
                      "Generator": (Nbt.INT, 1),
                      "Difficulty": (Nbt.INT, 0)})
        for key in ("SpawnX", "SpawnZ"):
            level[key] = (Nbt.INT, 0)
        level["cheatsEnabled"] = (Nbt.BYTE, 1)
        # A world standing still, as the Java capture holds its own.
        for rule in ("dodaylightcycle", "doweathercycle", "domobspawning", "randomtickspeed", "sendcommandfeedback"):
            if rule in level:
                level[rule] = (level[rule][0], 0)
        source.write(folder / "level.dat", **level)
        (folder / "levelname.txt").write_text(name)
        write_pack(folder)
        return folder


def bedrock_running() -> bool:
    return subprocess.run(["pgrep", "-f", "content/Minecraft.Windows.exe"], capture_output=True).returncode == 0


def write_pack(world: Path) -> None:
    """The behaviour pack holding each pair's setup as a function, listed in the world's packs."""
    pack = world / "behavior_packs" / "bedbug_pairs"
    functions = pack / "functions" / "pairs"
    functions.mkdir(parents=True)
    (pack / "manifest.json").write_text(json.dumps({
        "format_version": 2,
        "header": {"name": "Bedbug pairs", "description": "The scenes of tools/capture/pairs.py",
                   "uuid": PACK_UUID, "version": [1, 0, 0], "min_engine_version": [1, 21, 0]},
        "modules": [{"type": "data", "uuid": PACK_MODULE_UUID, "version": [1, 0, 0]}]}, indent=2))
    (functions / "rules.mcfunction").write_text("\n".join(RULES) + "\n")
    for pair in pairs.PAIRS:
        commands = pair.bedrock_commands()
        parts = [commands[start:start + FUNCTION_LINES] for start in range(0, len(commands), FUNCTION_LINES)]
        if len(parts) == 1:
            (functions / f"{pair.tag}.mcfunction").write_text("\n".join(commands) + "\n")
            continue
        for number, part in enumerate(parts):
            (functions / f"{pair.tag}_{number}.mcfunction").write_text("\n".join(part) + "\n")
        (functions / f"{pair.tag}.mcfunction").write_text(
            "".join(f"function pairs/{pair.tag}_{number}\n" for number in range(len(parts))))


def install_addons(world: Path, addons: list[PairAddon]) -> None:
    """The packs of the add-ons in the world, and the world's two pack lists naming them beside the
    pairs pack. The packs of an earlier run are taken out first, so the world plays only these."""
    for kind in ("behavior_packs", "resource_packs"):
        for old in (world / kind).glob(ADDON_PREFIX + "*"):
            shutil.rmtree(old)
    behaviour = [{"pack_id": PACK_UUID, "version": [1, 0, 0]}]
    resources = []
    for addon in addons:
        for pack in addon.packs():
            kind, listed = ("resource_packs", resources) if pack.is_resources else ("behavior_packs", behaviour)
            shutil.copytree(pack.folder, world / kind / f"{ADDON_PREFIX}{addon.name}_{pack.folder.name}")
            listed.append({"pack_id": pack.uuid, "version": pack.version})
    (world / "world_behavior_packs.json").write_text(json.dumps(behaviour))
    (world / "world_resource_packs.json").write_text(json.dumps(resources))


def bedrock_pairs(chosen: list[pairs.Pair], wanted: list[str] | None) -> list[pairs.Pair]:
    """The pairs one Bedrock run takes, which all carry the same add-on or none: the plain pairs when no
    tag is named, and the named ones otherwise."""
    if wanted is None:
        return [pair for pair in chosen if not pair.addon]
    if len({pair.addon for pair in chosen}) > 1:
        sys.exit("pairs: a Bedrock run takes pairs of one add-on, or of none; name them apart with --only")
    return chosen


def prepare(arguments, out: Path, chosen: list[pairs.Pair]) -> None:
    """The world and the settings for a Bedrock run, with options.txt kept to be put back."""
    if bedrock_running():
        sys.exit("pairs: a Bedrock game is already running; close it first")
    install = BedrockInstall.find()
    kept = out / "options.txt.before"
    if not kept.exists():
        kept.write_text(install.options.read_text())
    if not (KEPT_WORLD / "level.dat").exists() and (install.worlds / WORLD_FOLDER / "level.dat").exists():
        install.keep_world(KEPT_WORLD)
        print(f"pairs: the pairs world already in the game is kept in {KEPT_WORLD}")
    if (KEPT_WORLD / "level.dat").exists():
        world = install.copy_world(KEPT_WORLD)
        print(f"pairs: the kept world {KEPT_WORLD} is in place")
    else:
        world = install.write_world(arguments.seed)
    addons = sorted({pair.addon for pair in chosen if pair.addon})
    install_addons(world, [PairAddon(name) for name in addons])
    if addons:
        print("pairs: the world plays the add-ons " + ", ".join(addons))
    install.set_options({**pairs.BEDROCK_VIBRANT, **BEDROCK_CAMERA, "gfx_field_of_view": str(arguments.bedrock_fov)})
    print(f"pairs: world {WORLD_FOLDER} written and options.txt set; the original is in {kept}")


def restore(out: Path) -> None:
    kept = out / "options.txt.before"
    install = BedrockInstall.find()
    install.options.write_text(kept.read_text())
    kept.unlink()
    print("pairs: options.txt put back")
    if (install.worlds / WORLD_FOLDER / "level.dat").exists() and not (KEPT_WORLD / "level.dat").exists():
        install.keep_world(KEPT_WORLD)
        print(f"pairs: the world is kept in {KEPT_WORLD}; later runs reuse it")


def screen_of(picture: Image.Image) -> str:
    """Which of Bedrock's screens a 1060 by 689 picture shows: `exit` (the exit question), `title`
    (the bare title screen) or `other` (a world, a world list, a panel over the title screen)."""
    def stats(box):
        region = picture.convert("RGB").crop(box).resize((16, 16))
        pixels = list(region.get_flattened_data())
        mean = sum(sum(pixel) for pixel in pixels) / (3 * len(pixels))
        spread = sum(max(pixel) - min(pixel) for pixel in pixels) / len(pixels)
        return mean, spread
    if stats(EXIT_MESSAGE)[0] < 25:
        return "exit"
    if all(mean > 120 and spread < 30 for mean, spread in map(stats, TITLE_BUTTONS)):
        return "title"
    return "other"


def strip_changed(before: Image.Image, after: Image.Image) -> bool:
    """Whether the bottom strip of the window, where the chat field sits, differs between two pictures."""
    strips = [one.convert("L").crop(CHAT_STRIP).resize((265, 22)) for one in (before, after)]
    pairs_of = zip(strips[0].get_flattened_data(), strips[1].get_flattened_data())
    return sum(abs(a - b) for a, b in pairs_of) / (265 * 22) > 0.5


def changed(before: Image.Image, after: Image.Image) -> bool:
    """Whether two pictures of the window differ by more than a few levels on average."""
    small = [one.convert("L").resize((64, 42)) for one in (before, after)]
    pairs_of = zip(small[0].get_flattened_data(), small[1].get_flattened_data())
    return sum(abs(a - b) for a, b in pairs_of) / (64 * 42) > 4


def to_title(mcp: BedrockMcp) -> None:
    """Brings the bare title screen up: answers Cancel to the exit question, and presses Escape only
    while neither that question nor the title screen shows, which closes a panel over it."""
    for _ in range(6):
        screen = screen_of(mcp.picture(1060, 689))
        if screen == "title":
            return
        if screen == "exit":
            mcp.click(*EXIT_CANCEL)
        else:
            mcp.key("escape")
        time.sleep(2)
    sys.exit("pairs: Bedrock never showed its title screen; see bedrock/menu-*.png, or pass --menu \"\" "
             "when a world is already open")


def open_world(arguments, mcp: BedrockMcp, pictures: Path) -> float:
    """Runs the `--menu` steps, saving a picture after each: `title` (the bare title screen),
    `key:<name>`, `click:<x>:<y>` at the window's point, or `wait:<ms>`. A click or a key that leaves
    the window as it was is tried again twice before the run stops. Answers the monotonic time the last
    step ended, which stands for the moment the world opened."""
    opened = time.monotonic()
    for number, step in enumerate(filter(None, arguments.menu.split(","))):
        kind, _, rest = step.partition(":")
        if kind == "title":
            to_title(mcp)
        elif kind == "wait":
            time.sleep(int(rest) / 1000)
        else:
            for attempt in range(3):
                before = mcp.picture(1060, 689)
                if kind == "click":
                    x, y = rest.split(":")
                    mcp.click(float(x), float(y))
                    time.sleep(3)
                else:
                    mcp.key(rest)
                    time.sleep(1.5)
                after = mcp.picture(1060, 689)
                if screen_of(after) == "exit":
                    sys.exit(f"pairs: menu step {step} opened Bedrock's exit question; see bedrock/menu-{number}.png")
                if changed(before, after):
                    break
            else:
                mcp.picture(640, 360).save(pictures / f"menu-{number}.png")
                sys.exit(f"pairs: menu step {step} changed nothing in three tries; see bedrock/menu-{number}.png")
        opened = time.monotonic()
        mcp.picture(640, 360).save(pictures / f"menu-{number}.png")
    time.sleep(arguments.load_seconds)
    return opened


def shoot(arguments, out: Path, chosen: list[pairs.Pair]) -> None:
    """Takes each scene's picture in the open world, and records beside the pictures where Bedrock's
    clouds stood in each (`pairs.CLOCKS`): the client ticks since the world opened, which Bedrock drifts
    its clouds by (FINDINGS-RE 83), counted as 20 a second from the last `--menu` step. With no `--menu`
    the world was opened earlier and no clock is recorded."""
    pictures = out / "bedrock"
    pictures.mkdir(parents=True, exist_ok=True)
    clocks = pairs.recorded_clocks(pictures)
    mcp = BedrockMcp.from_config()
    mcp.connect(120)
    opened = open_world(arguments, mcp, pictures) if arguments.menu else None
    mcp.chat("/function pairs/rules")
    for pair in sorted(chosen, key=lambda pair: pair.weather != "clear"):
        mcp.chat(f"/tp @s {pair.camera()}")
        time.sleep(arguments.chunk_seconds)
        mcp.chat(f"/function pairs/{pair.tag}")
        time.sleep(arguments.settle_seconds)
        mcp.picture(*arguments.size).save(pictures / f"{pair.name}.png")
        clocks.pop(pair.name, None)
        if opened is not None:
            clocks[pair.name] = round((time.monotonic() - opened) * 20) % pairs.CLOUD_ROUND
        (pictures / pairs.CLOCKS).write_text(json.dumps(clocks, indent=1, sort_keys=True) + "\n")
        print(f"pairs: Bedrock {pair.name}, cloud clock {clocks.get(pair.name, 'not known')}")


def drive(arguments) -> None:
    """One action on the running game: `key <name>`, `chat <line>`, `click <x> <y>` or `picture <file>`."""
    mcp = BedrockMcp.from_config()
    mcp.connect(30)
    action, *words = arguments.action
    value = " ".join(words)
    if action == "key":
        mcp.key(value)
    elif action == "chat":
        mcp.chat(value)
    elif action == "click":
        mcp.click(float(words[0]), float(words[1]))
    elif action == "picture":
        mcp.picture(*arguments.size).save(value)
    else:
        sys.exit(f"pairs: unknown action {action}")


def java(arguments, out: Path, chosen: list[pairs.Pair]) -> None:
    """Shoots the plain pairs with `--addons` (or the capture pack), then the pairs of each add-on in a run
    with that add-on alone, whose pictures join the plain ones. The clouds stand at the clocks of
    `--clocks`, else at those recorded beside the run's Bedrock pictures, else at each pair's own."""
    pictures = out / arguments.java_dir
    clocks = json.loads(Path(arguments.clocks).read_text()) if arguments.clocks \
        else pairs.recorded_clocks(out / "bedrock")
    for addon in sorted({pair.addon for pair in chosen}):
        group = [pair for pair in chosen if pair.addon == addon]
        suffix = f"-{addon}" if addon else ""
        target = out / f"{arguments.java_dir}{suffix}"
        addons = str(PairAddon(addon).archive(out / f"addons{suffix}").parent) if addon else arguments.addons
        capture_java(arguments, group, out / f"java-scenes{suffix}.txt", target, addons, clocks)
        if addon:
            pictures.mkdir(parents=True, exist_ok=True)
            for picture in target.glob("*.png"):
                picture.replace(pictures / picture.name)


def capture_java(arguments, group: list[pairs.Pair], scene_file: Path, target: Path, addons: str | None,
                 clocks: dict[str, int]) -> None:
    scene_file.write_text("\n".join(pairs.java_lines(group, clocks)))
    command = [sys.executable, str(HERE / "capture.py"), "--version", arguments.version, "--seed", arguments.seed,
               "--scene-file", str(scene_file), "--out", str(target)]
    if arguments.world:
        command += ["--world", arguments.world]
    if addons:
        command += ["--addons", addons]
    if arguments.mod_resources:
        command += ["--mod-resources", arguments.mod_resources]
    if arguments.bedrock_defaults:
        command.append("--bedrock-defaults")
    if arguments.ungraded:
        command.append("--ungraded")
    if subprocess.run(command, cwd=ROOT).returncode != 0:
        sys.exit("pairs: the Java capture failed")


def bar_fov(image: Image.Image) -> float | None:
    """The horizontal field of view from scene 00, whose red bar reaches 10.5 blocks either side of the
    view's line at 19.5 blocks ahead."""
    rgb = image.convert("RGB")
    width, height = rgb.size
    pixels = rgb.tobytes()
    red = [x for x in range(width) for y in [height // 2 + offset for offset in range(-height // 4, height // 4, 4)]
           if pixels[3 * (y * width + x)] > pixels[3 * (y * width + x) + 1] + 40]
    if not red:
        return None
    span = max(red) - min(red) + 1
    return math.degrees(2 * math.atan(width * (10.5 / 19.5) / span))


def matched(bedrock: Image.Image, size: tuple[int, int]) -> Image.Image:
    """The Bedrock picture cut to the Java picture's shape about its middle and scaled to its size."""
    width, height = bedrock.size
    wanted = size[0] / size[1]
    if width / height > wanted:
        cut = round(height * wanted)
        bedrock = bedrock.crop(((width - cut) // 2, 0, (width + cut) // 2, height))
    else:
        cut = round(width / wanted)
        bedrock = bedrock.crop((0, (height - cut) // 2, width, (height + cut) // 2))
    return bedrock.resize(size, Image.Resampling.LANCZOS)


def measure(java_file: Path, bedrock_file: Path, matched_file: Path) -> tuple[Image.Image, Image.Image, Means, Means]:
    """Java's picture, Bedrock's cut to its shape (saved as `matched_file`) and each one's region means."""
    java_image = Image.open(java_file).convert("RGB")
    bedrock_image = matched(Image.open(bedrock_file).convert("RGB"), java_image.size)
    bedrock_image.save(matched_file)
    return java_image, bedrock_image, Means.of(java_file), Means.of(matched_file)


def compare(out: Path, chosen: list[pairs.Pair], java_dir: str) -> None:
    side = out / ("side" if java_dir == "java" else f"side-{java_dir}")
    side.mkdir(exist_ok=True)
    rows, moves, notes = [], [], []
    for pair in chosen:
        java_file, bedrock_file = out / java_dir / f"{pair.name}.png", out / "bedrock" / f"{pair.name}.png"
        if not (java_file.exists() and bedrock_file.exists()):
            notes.append(f"{pair.name}: " + ", ".join(f"no {half} picture" for half, file in
                                                       (("Java", java_file), ("Bedrock", bedrock_file))
                                                       if not file.exists()))
            continue
        java_image, bedrock_image, java_means, bedrock_means = measure(
            java_file, bedrock_file, side / f"{pair.name}-bedrock-matched.png")
        rows += [[pair.name, "Java"] + java_means.row(), [pair.name, "Bedrock"] + bedrock_means.row()]
        moves.append([pair.name, str(java_means.largest_move(bedrock_means))] + java_means.moves(bedrock_means))
        width, height = java_image.size
        both = Image.new("RGB", (width * 2, height + 24), "black")
        both.paste(java_image, (0, 24))
        both.paste(bedrock_image, (width, 24))
        label = ImageDraw.Draw(both)
        label.text((8, 6), f"Java + Bedbug  {pair.name}", fill="white")
        label.text((width + 8, 6), f"Bedrock  {pair.name}", fill="white")
        both.save(side / f"{pair.name}.png")
        if pair.tag == "00":
            fovs = {half: bar_fov(image) for half, image in (("Java", java_image), ("Bedrock", bedrock_image))}
            notes.append("00-fov: horizontal field of view measured from the red bar: " + ", ".join(
                f"{half} {value:.1f} degrees" if value else f"{half} not found" for half, value in fovs.items()))
    text = ("Mean R/G/B of the whole frame and of its top 30, middle 30 to 65 and low 65 to 100 percent of rows. "
            "Bedrock's picture is cut to Java's shape and scaled to its size first.\n\n")
    text += table(["scene", "edition", "all", "top", "mid", "low"], rows)
    text += "\n## Java less Bedrock\n\n" + table(["scene", "largest", "all", "top", "mid", "low"], moves)
    if notes:
        text += "\n" + "\n".join(f"- {note}" for note in notes) + "\n"
    (out / ("means.md" if java_dir == "java" else f"means-{java_dir}.md")).write_text(text)
    print(text)


def main() -> int:
    usage = __doc__ or ""
    parser = argparse.ArgumentParser(description=usage.split("\n\n")[0],
                                     formatter_class=argparse.RawDescriptionHelpFormatter, epilog=usage)
    parser.add_argument("step", choices=("java", "prepare", "shoot", "restore", "compare", "drive"))
    parser.add_argument("action", nargs="*", help="for drive: key <name>, chat <line> or picture <file>")
    parser.add_argument("--out", type=Path, help="default scratchpad/pairs/<today>")
    parser.add_argument("--only", help="scene tags, comma separated, such as 04,06")
    parser.add_argument("--seed", default=pairs.SEED)
    parser.add_argument("--version", default="26.2", help="the Java version (default 26.2)")
    parser.add_argument("--java-dir", default="java",
                        help="the folder under the output holding Java's pictures, so pictures of two builds can be "
                        "compared; any other name writes side-<name>/ and means-<name>.md")
    parser.add_argument("--world", help="a Java world an earlier capture kept, so its trees stand where they stood")
    parser.add_argument("--addons", help="for java: a directory of add-ons the Java half installs in place of the "
                        "capture pack, whose test content and 32 texel blocky shadows a player's game lacks")
    parser.add_argument("--clocks", help="for java: a json of cloud clocks by pair name, in place of the clocks "
                        "recorded beside the run's Bedrock pictures")
    parser.add_argument("--ungraded", action="store_true", help="for java: also write each frame as the colour "
                        "grade reads it, for tools/capture/ungraded.py")
    parser.add_argument("--bedrock-defaults", action="store_true", help="for java: agree to Mojang's downloads, as a "
                        "player with Vibrant Visuals has")
    parser.add_argument("--mod-resources", help="for java: a resource pack zip the Java half carries, such as labPBR maps")
    parser.add_argument("--bedrock-fov", type=int, default=70,
                        help="Bedrock's field of view setting; scene 00 measures both editions' (default 70)")
    parser.add_argument("--menu", default=MENU,
                        help="steps that open the newest world from the title screen before shooting: key:<name>, "
                        "click:<x>:<y> on the hidden 1060 by 689 window, wait:<ms>. Empty when the world is open")
    parser.add_argument("--load-seconds", type=int, default=40, help="the wait for the world to open")
    parser.add_argument("--chunk-seconds", type=int, default=15, help="the wait after each teleport for its land")
    parser.add_argument("--settle-seconds", type=int, default=15, help="the wait after a scene's commands")
    parser.add_argument("--size", type=int, nargs=2, default=(1280, 720), help="Bedrock's picture size")
    arguments = parser.parse_args()

    out = (arguments.out or ROOT / "scratchpad" / "pairs" / datetime.date.today().isoformat()).resolve()
    out.mkdir(parents=True, exist_ok=True)
    wanted = arguments.only.split(",") if arguments.only else None
    chosen = [pair for pair in pairs.PAIRS if wanted is None or pair.tag in wanted]
    steps = {"java": lambda: java(arguments, out, chosen),
             "prepare": lambda: prepare(arguments, out, bedrock_pairs(chosen, wanted)),
             "shoot": lambda: shoot(arguments, out, bedrock_pairs(chosen, wanted)), "restore": lambda: restore(out),
             "compare": lambda: compare(out, chosen, arguments.java_dir), "drive": lambda: drive(arguments)}
    steps[arguments.step]()
    return 0


if __name__ == "__main__":
    sys.exit(main())
