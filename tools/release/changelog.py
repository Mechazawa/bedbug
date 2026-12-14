#!/usr/bin/env python3
"""Prints the section of CHANGELOG.md for one version, without its heading.

    python3 tools/release/changelog.py 1.8.6

Exits non-zero when CHANGELOG.md has no section for the version, so a release cannot go out without one.
"""

import re
import sys
from pathlib import Path

CHANGELOG = Path(__file__).resolve().parents[2] / "CHANGELOG.md"


def section(version: str, text: str) -> str | None:
    found = re.search(rf"^## v?{re.escape(version)}\s*$(.*?)(?=^## |\Z)", text, re.MULTILINE | re.DOTALL)
    return found.group(1).strip() if found else None


def main() -> int:
    if len(sys.argv) != 2:
        sys.exit("usage: changelog.py <version>")
    body = section(sys.argv[1].removeprefix("v"), CHANGELOG.read_text())
    if not body:
        sys.exit(f"changelog: CHANGELOG.md has no section '## v{sys.argv[1].removeprefix('v')}'")
    print(body)
    return 0


if __name__ == "__main__":
    sys.exit(main())
