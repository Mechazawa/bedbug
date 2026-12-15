"""What the release scripts share: picking the mod jars, reading a version's build properties and
building a multipart body."""
import json
import re
import sys
import uuid
from pathlib import Path

JAR_PATH = re.compile(r"versions/([^/]+)/build/libs/[^/]+\.jar$")


def gradle_property(minecraft, key):
    properties = Path("versions") / minecraft / "gradle.properties"
    if not properties.exists():
        return None
    for line in properties.read_text().splitlines():
        if line.startswith(f"{key}="):
            return line.split("=", 1)[1]
    return None


def prerelease(minecraft):
    """Whether the build targets a snapshot, pre-release or release candidate, which neither site lists a game version for."""
    return "-" in (gradle_property(minecraft, "deps.minecraft") or "")


def mod_jars(paths):
    """The mod jar of each Minecraft version among the paths, keyed by that version."""
    jars = {}
    for jar in paths:
        match = JAR_PATH.search(jar.as_posix())
        if jar.name.endswith(("-sources.jar", "-dev.jar", "-javadoc.jar")) or match is None:
            continue
        minecraft = match.group(1)
        if prerelease(minecraft):
            print(f"{jar}: built against a Minecraft pre-release, skipped")
            continue
        jars[minecraft] = jar
    if not jars:
        sys.exit("no mod jars among the arguments")
    return jars


def release_type(version):
    for kind in ("alpha", "beta"):
        if f"-{kind}" in version:
            return kind
    return "release"


def sort_key(minecraft):
    return [int(part) for part in re.findall(r"\d+", minecraft)]


def multipart(json_field, data, jar):
    boundary = uuid.uuid4().hex
    head = (
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"{json_field}\"\r\n"
        f"Content-Type: application/json\r\n\r\n{json.dumps(data)}\r\n"
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{jar.name}\"\r\n"
        "Content-Type: application/java-archive\r\n\r\n"
    )
    body = head.encode() + jar.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
    return body, f"multipart/form-data; boundary={boundary}"
