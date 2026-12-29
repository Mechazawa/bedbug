"""The mod's Java source, read for the names it acts on."""

import collections
import re
from pathlib import Path

JAVA = Path(__file__).resolve().parents[2] / "src/main/java/at/ioexception/mcaddon"

METHOD = re.compile(
    r"^[ \t]*(?:(?:public|private|protected|static|final|abstract|synchronized|default)\s+)+"
    r"(?:[\w.<>,\[\]?\s]+\s+)?(\w+)\s*\([^;{]*\)\s*(?:throws [\w.,\s]+)?\{",
    re.M,
)


def text(path):
    return path.read_text(encoding="utf-8")


def uncommented(source):
    """Java with its comments blanked, so a Stonecutter branch cannot be read as live source."""
    out = []
    index = 0
    inside = None
    while index < len(source):
        letter = source[index]
        if inside:
            out.append(letter)
            if letter == "\\":
                index += 1
                if index < len(source):
                    out.append(source[index])
            elif letter == inside:
                inside = None
            index += 1
            continue
        if letter in "\"'":
            inside = letter
            out.append(letter)
        elif source.startswith("//", index):
            end = source.find("\n", index)
            end = len(source) if end < 0 else end
            out.append(" " * (end - index))
            index = end
            continue
        elif source.startswith("/*", index):
            end = source.find("*/", index)
            end = len(source) if end < 0 else end + 2
            out.append("".join(letter if letter == "\n" else " " for letter in source[index:end]))
            index = end
            continue
        else:
            out.append(letter)
        index += 1
    return "".join(out)


def balanced(body, start):
    """The text between the parenthesis at or after `start` and its match."""
    open_at = body.index("(", start)
    depth = 0
    for i in range(open_at, len(body)):
        if body[i] == "(":
            depth += 1
        elif body[i] == ")":
            depth -= 1
            if depth == 0:
                return body[open_at + 1:i]
    raise ValueError("unterminated argument list")


def braced(body, start):
    """The text from the brace at or after `start` to its match, the opening brace included."""
    open_at = body.index("{", start)
    depth = 0
    for i in range(open_at, len(body)):
        if body[i] == "{":
            depth += 1
        elif body[i] == "}":
            depth -= 1
            if depth == 0:
                return body[open_at:i]
    raise ValueError("unterminated block")


def bodies(source):
    """Every method in a file, by name, each overload's body without its braces.

    A brace inside a string literal is counted like any other, so a method whose braces never
    balance before the end of the file is left out.
    """
    found = collections.defaultdict(list)
    for match in METHOD.finditer(source):
        try:
            found[match.group(1)].append(braced(source, match.end() - 1)[1:])
        except ValueError:
            continue
    return found


def literals(path, marker):
    """The string literals of an `X = Set.of(...)`, `List.of(...)` or `Map.of(...)`, in order."""
    body = text(path)
    at = body.index(marker)
    return re.findall(r'"([^"]+)"', balanced(body, body.index(".of", at)))


def literal_set(path, marker):
    return set(literals(path, marker))


def switch_cases(path, marker):
    """The `case "..."` labels of the switch that follows `marker`, that switch only.

    Depth counting stops at the closing brace of the switch, so a nested switch in a helper
    below it contributes nothing.
    """
    body = text(path)
    switch = braced(body, body.index("switch", body.index(marker)))
    return set(re.findall(r'case\s+((?:"[^"]*"\s*,?\s*)+)->', switch))


def case_labels(path, marker):
    return {name for group in switch_cases(path, marker)
            for name in re.findall(r'"([^"]*)"', group)}


def table_keys(path):
    """The names an `entry("...", ...)` of a `Map.ofEntries` table in the file is keyed by."""
    return set(re.findall(r'\bentry\(\s*"([^"]+)"', text(path)))
