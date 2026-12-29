"""Mojang's published material the censuses measure against, and the JSON dialect it is written in."""

import json
from pathlib import Path

SCRATCHPAD = Path(__file__).resolve().parents[2] / "scratchpad"
SAMPLES = SCRATCHPAD / "bedrock/bedrock-samples"
# The published `@minecraft/*` npm packages `fetch.sh` unpacks.
PACKAGES = SCRATCHPAD / "mcapi"


def lenient(path, **options):
    """One of Mojang's JSON files, whose comments and trailing commas `json` alone refuses.

    Half of the vanilla entity files carry a `//` comment beside a value or a comma before a
    closing brace. The game reads them, so a census that skipped them would measure a smaller
    vocabulary than the one Mojang ships.
    """
    return lenient_text(path.read_text(encoding="utf-8-sig"), **options)


def lenient_text(body, **options):
    """The same reader, for JSON that arrived as text rather than as a file of its own.

    `options` go to `json.loads`, such as `parse_float` to keep a number as it was written.
    """
    out = []
    trailing_comma = None
    index = 0
    while index < len(body):
        character = body[index]
        if character == '"':
            end = index + 1
            while end < len(body):
                if body[end] == "\\":
                    end += 2
                    continue
                if body[end] == '"':
                    break
                end += 1
            out.append(body[index:end + 1])
            trailing_comma = None
            index = end + 1
        elif body.startswith("//", index):
            index = body.find("\n", index)
            if index < 0:
                break
        elif body.startswith("/*", index):
            end = body.find("*/", index)
            if end < 0:
                break
            index = end + 2
        else:
            if character in "}]" and trailing_comma is not None:
                out[trailing_comma] = ""
            if character == ",":
                trailing_comma = len(out)
            elif not character.isspace():
                trailing_comma = None
            out.append(character)
            index += 1

    return json.loads("".join(out), **options)
