#!/usr/bin/env python3
"""Syncs the Modrinth project page with the repository: the description from docs/modrinth.md and the
gallery from docs/images/. Nothing else of the project is changed. The token is read from
MODRINTH_TOKEN, else MODRINTH_PAT, and needs the write-project scope (Modrinth's PROJECT_WRITE).

A picture counts as uploaded when a gallery entry's raw file has the same bytes. Any other gallery
entry is deleted before the new pictures are uploaded, as Modrinth refuses an upload to a full gallery."""
import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

API = "https://api.modrinth.com/v2"
PROJECT = "azrJ8PlV"
USER_AGENT = "bedbug-release-tools"
ROOT = Path(__file__).resolve().parents[2]
BODY = ROOT / "docs" / "modrinth.md"
IMAGES = ROOT / "docs" / "images"
FEATURED = "hero.jpg"

# Title and description of each picture in docs/images/.
CAPTIONS = {
    "hero.jpg": ("A picnic at sunset", "The Bedbug Showcase add-on at sunset, with Vibrant Visuals on."),
    "point-lights-plus.jpg": (
        "Point Lights+: blocks cast shadows",
        "With Block Light Quality at Point Lights+, solid blocks between a light and a surface cast shadows, "
        "here torches between two stone posts."),
    "vv-reflections.jpg": (
        "Reflections: Bedrock and Java",
        "The same pool in Bedrock with Vibrant Visuals (left) and in Java with Bedbug and Iris (right)."),
    "vv-water.jpg": (
        "Under water: Bedrock and Java",
        "Caustics on the floor of a flooded room in Bedrock with Vibrant Visuals (left) and in Java with "
        "Bedbug and Iris (right)."),
    "vv-materials.jpg": (
        "Materials: Bedrock and Java",
        "Copper, gold, diamond and glowing blocks in Bedrock with Vibrant Visuals (left) and in Java with "
        "Bedbug and Iris (right)."),
    "download-consent.jpg": (
        "Bedrock's visual files, only if you agree",
        "Bedbug asks before it downloads Mojang's Vibrant Visuals files from Mojang's public bedrock-samples "
        "repository."),
    "mobs.jpg": (
        "Bedrock add-on mobs in Java Edition",
        "Bedbugs and lumen moths from the Bedbug Showcase add-on, with their own models and animations, on a "
        "quilt under cherry trees."),
    "form.jpg": ("Script forms", "A form opened by an add-on's script through @minecraft/server-ui."),
    "camera-preset.jpg": ("Camera presets", "The player's own view (left) and an add-on's camera preset (right)."),
    "install-card.jpg": (
        "Drop an add-on onto the window",
        "Drag a .mcaddon file onto the game window and Bedbug says what it holds before it installs."),
    "tour.jpg": (
        "The Vibrant Visuals Tour",
        "A stage of the Vibrant Visuals Tour add-on and its menu. The tour comes with Bedbug and is also a "
        "separate download on the release page."),
    "addons-screen.jpg": ("The Add-Ons screen", "Every installed add-on, with its packs and modules."),
    "pack-settings.jpg": ("Add-on settings", "The settings an add-on declares in its manifest, as Bedrock shows them."),
    "dialogue.jpg": ("NPC dialogue", "An add-on's NPC dialogue, with the speaker drawn beside the text."),
    "items.jpg": ("Add-on items", "An add-on's items and blocks in their own creative tab."),
    "biome.jpg": (
        "An add-on's own biome",
        "The Bedbug Showcase's meadow at sunset, with its straw-coloured grass and its fog, and one bedbug "
        "in it."),
    "download-progress.jpg": ("Download progress", "You can play while the block materials download."),
    "colour-grading.jpg": ("An add-on's color grade", "The meadow's colour grade, off on the left and on on the right."),
}


class MissingScope(Exception):
    pass


class Modrinth:
    def __init__(self, token, dry_run):
        self.token = token
        self.dry_run = dry_run

    def send(self, method, url, body=None, content_type=None, authorize=True):
        headers = {"User-Agent": USER_AGENT}
        if self.token and authorize:
            headers["Authorization"] = self.token
        if content_type:
            headers["Content-Type"] = content_type
        request = urllib.request.Request(url, data=body, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            message = f"{method} {url} failed: {error.code} {error.read().decode(errors='replace')}"
            if error.code == 401 and method != "GET":
                raise MissingScope(message) from error
            sys.exit(message)

    def project(self):
        return json.loads(self.send("GET", f"{API}/project/{PROJECT}"))

    def write(self, method, path, query=None, body=None, content_type=None, note=""):
        url = f"{API}/project/{PROJECT}{path}"
        if query:
            url += "?" + urllib.parse.urlencode(query)
        print(f"{method} {url}{note}")
        if not self.dry_run:
            self.send(method, url, body, content_type)


def pictures():
    """The gallery's files: those the description links in their order, then the rest in CAPTIONS order."""
    linked = re.findall(r"docs/images/([\w.-]+\.jpg)", BODY.read_text())
    present = {path.name for path in IMAGES.glob("*.jpg")}
    names = list(dict.fromkeys(linked + [name for name in CAPTIONS if name in present] + sorted(present)))
    uncaptioned = [name for name in names if name not in CAPTIONS]
    if uncaptioned:
        sys.exit(f"add a title and description to CAPTIONS for: {', '.join(uncaptioned)}")
    return [IMAGES / name for name in names]


def sync(modrinth):
    project = modrinth.project()

    body = BODY.read_text()
    if project["body"] != body:
        modrinth.write("PATCH", "", body=json.dumps({"body": body}).encode(), content_type="application/json",
                       note=f" body={BODY.relative_to(ROOT)}")

    # A list per content, so that a second entry with the same bytes is left over and deleted.
    uploaded = {}
    for entry in project["gallery"]:
        uploaded.setdefault(modrinth.send("GET", entry["raw_url"], authorize=False), []).append(entry)

    # Deletes go first: Modrinth refuses an upload to a full gallery.
    kept = [(picture, uploaded[image].pop() if uploaded.get(image := picture.read_bytes()) else None)
            for picture in pictures()]
    for entries in uploaded.values():
        for entry in entries:
            modrinth.write("DELETE", "/gallery", {"url": entry["url"]}, note=f" title={entry['title']!r}")

    for ordering, (picture, entry) in enumerate(kept):
        title, description = CAPTIONS[picture.name]
        wanted = {"title": title, "description": description, "ordering": ordering,
                  "featured": picture.name == FEATURED}
        query = {**wanted, "featured": json.dumps(wanted["featured"])}
        if entry is None:
            modrinth.write("POST", "/gallery", {"ext": "jpg", **query}, picture.read_bytes(), "image/jpeg",
                           note=f" file={picture.relative_to(ROOT)}")
            continue
        changed = {key: query[key] for key, value in wanted.items() if entry[key] != value}
        if changed:
            modrinth.write("PATCH", "/gallery", {"url": entry["url"], **changed})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dry-run", action="store_true",
                        help="read the live page and print the writes, send none of them")
    parser.add_argument("--notice-on-missing-scope", action="store_true",
                        help="when the token may not write the project, print a workflow notice and succeed")
    args = parser.parse_args()

    token = os.environ.get("MODRINTH_TOKEN") or os.environ.get("MODRINTH_PAT")
    if not token and not args.dry_run:
        sys.exit("neither MODRINTH_TOKEN nor MODRINTH_PAT is set")

    try:
        sync(Modrinth(token, args.dry_run))
    except MissingScope as error:
        if not args.notice_on_missing_scope:
            sys.exit(str(error))
        print(f"::notice::The Modrinth page was not synced: the token may lack the write-project scope. {error}")


if __name__ == "__main__":
    main()
