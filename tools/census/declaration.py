#!/usr/bin/env python3
"""Every read of an entity component that ignores which component groups are on.

An entity's components are its definition's top level plus its live component groups, and Bedrock
reads a component from that live set. `EntityComponents` answers from the live set by default
(`live`, `has`, `text`, `number`, `flag`, `list`, `names`, `families`). A read of the definition
alone sees no group, so a pack that switches the component on the way Bedrock does is told it is
off: Mojang writes `minecraft:ageable` in a group in thirty-four of the thirty-five vanilla entities
that age, and `minecraft:attack_cooldown` only ever in one.

This census finds every such read in the source and fails on one that is not on `ALLOWED` below
with the reason it has to ignore the groups. What is checked is the call, wherever it is, so a read
elsewhere of the same component name cannot stand in for it.

A narrow read is one of:

- `EntityComponents.topLevel`, the top level alone;
- `new EntityComponents(...)`, an entity with no group on;
- `.components()`, `.componentGroups()` or `.families()` on an entity definition (a receiver named
  `definition`, `definition()`, `definitionOf(...)` or `own`), in a file that names
  `ServerEntityDefinition` or `AddonEntity`.

`registry/` and `convert/` are left out: they run as the pack is read and the types are registered,
before any entity exists to have a group on. So are the definition records under `bedrock/` that
parse what they are given.

    python3 tools/census/declaration.py            # every narrow read, then what has no reason
    python3 tools/census/declaration.py --strict   # exits non-zero while one has no reason, or a
                                                   # reason names a read that is gone
"""

import argparse
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from javasource import JAVA, text  # noqa: E402
from mojang import SAMPLES, lenient  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
SOURCES = (JAVA, ROOT / "src/gametest/java/at/ioexception/mcaddon")
SKIPPED = ("registry/", "convert/", "entity/EntityComponents.java")
PARSERS = re.compile(r"bedrock/behaviour/\w+Definition\.java$")

NARROW = (
    ("top level", re.compile(r"\.topLevel\(")),
    ("no group on", re.compile(r"\bnew EntityComponents\(")),
    ("definition", re.compile(r"\b(?:definition\(\)|definitionOf\([^()]*(?:\([^()]*\))?[^()]*\)|definition|own)"
                              r"\s*\.\s*(?:components|componentGroups|families)\(\)")),
)
NAMES_DEFINITIONS = re.compile(r"\bServerEntityDefinition\b|\bAddonEntity\b")

# A member is found by its modifier, which every method and constructor in this source carries.
MEMBER = re.compile(r"^\s+(?:@\w+\s+)*(?:(?:public|private|protected|static|final|synchronized|abstract)\s+)+"
                    r"(?:<[^>]+>\s+)?(?:[\w.$<>\[\]?, ]+\s+)?(\w+)\s*\(")

# Each read that ignores the groups, by file and the member it is in, and why it has to.
ALLOWED = {
    ("entity/AddonEntity.java", "components"):
        "makes the live set itself, from the type's definition",
    ("entity/StatedAttributes.java", "forType"):
        "the type's attributes, fixed at registration before any group can be on; a group's own "
        "value is set on the entity by StatedAttributes.refresh",
    ("entity/StatedAttributes.java", "refresh"):
        "tells a body a group brought from the top level's, which is how a group bringing "
        "minecraft:health sets the health as well as the ceiling",
    ("entity/AddonEntity.java", "pathing"):
        "a navigation a group brings outranks the top level's, so it has to know which is which",
    ("entity/AddonEntity.java", "addGoals"):
        "Java builds every goal before the entity exists; each group's goals run only while it is on",
    ("entity/AddonEntity.java", "has"):
        "scoped to the one group, or the top level, a goal was declared in",
    ("entity/AddonEntity.java", "beside"):
        "scoped to the one group, or the top level, a goal was declared in",
    ("server/EntityPropertySync.java", "seed"):
        "the variant, mark variant and skin an entity starts with; a group's value is applied as "
        "it arrives, by EntityEvents.applyComponent",
    ("script/surface/EntityMembers.java", "packComponent"):
        "an entity Java runs with a class of its own, which no component group reaches",
    ("script/surface/EntityMembers.java", "packComponents"):
        "an entity Java runs with a class of its own, which no component group reaches",
    ("bedrock/behaviour/Families.java", "of"):
        "an entity Java runs with a class of its own, which no component group reaches",
    ("gametest/BehaviourGameTests.java", "anEntityWearsWhatItsTableRolled"):
        "the table is rolled as the entity is made, when only the top level is on, so the test asks "
        "whether the installed pack states it there",
}


def narrow_reads():
    """(file, member, kind, line number, line) for every read that ignores the groups."""
    found = []
    for source in SOURCES:
        for path in sorted(source.rglob("*.java")):
            relative = path.relative_to(source).as_posix()
            if relative.startswith(SKIPPED) or PARSERS.search(relative):
                continue

            body = text(path)
            names_definitions = NAMES_DEFINITIONS.search(body)
            member = None
            for number, line in enumerate(body.splitlines(), 1):
                declared = MEMBER.match(line)
                if declared and not line.rstrip().endswith(";"):
                    member = declared.group(1)
                stripped = line.strip()
                if stripped.startswith(("*", "/*", "//")):
                    continue
                for kind, pattern in NARROW:
                    if kind == "definition" and not names_definitions:
                        continue
                    if pattern.search(line):
                        found.append((relative, member, kind, number, stripped))
    return found


def grouped_counts(samples):
    """Per component, how many vanilla entities write it in a group and not at the top level."""
    grouped = {}
    folder = samples / "behavior_pack" / "entities"
    if not folder.is_dir():
        return grouped
    for path in sorted(folder.glob("*.json")):
        try:
            body = lenient(path)["minecraft:entity"]
        except (KeyError, ValueError):
            continue
        declared = set((body.get("components") or {}).keys())
        for name in {name for group in (body.get("component_groups") or {}).values() for name in group}:
            if name not in declared:
                grouped[name] = grouped.get(name, 0) + 1
    return grouped


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--samples", type=Path, default=SAMPLES)
    parser.add_argument("--strict", action="store_true",
                        help="exit non-zero while a narrow read has no reason, or a reason no read")
    arguments = parser.parse_args()

    reads = narrow_reads()
    grouped = grouped_counts(arguments.samples)
    unexplained = [read for read in reads if (read[0], read[1]) not in ALLOWED]
    stale = sorted(set(ALLOWED) - {(read[0], read[1]) for read in reads})

    print("Reads of an entity component that ignore the live groups: %d" % len(reads))
    print("Of those, with no reason on the allow list:                %d" % len(unexplained))
    print("Reasons naming a read that is gone:                        %d" % len(stale))

    print()
    print("Allowed:")
    for (relative, member), reason in sorted(ALLOWED.items()):
        count = sum(1 for read in reads if (read[0], read[1]) == (relative, member))
        if count:
            print("  %s %s (%d): %s" % (relative, member, count, reason))

    if unexplained:
        print()
        print("No reason given. Read the live set (`components().live`, `has`, `number`, ...), or add")
        print("the member to ALLOWED with why it has to ignore the groups:")
        for relative, member, kind, number, line in unexplained:
            names = re.findall(r'"(minecraft:[^"]+)"', line)
            counts = ", ".join("%s in %d vanilla groups" % (name, grouped.get(name, 0)) for name in names)
            print("  %s:%d %s [%s] %s%s" % (relative, number, member, kind, line,
                                            "  (%s)" % counts if counts else ""))

    if stale:
        print()
        print("Allowed, but no narrow read is left there; take the entry out:")
        for relative, member in stale:
            print("  %s %s" % (relative, member))

    return 1 if arguments.strict and (unexplained or stale) else 0


if __name__ == "__main__":
    sys.exit(main())
