#!/usr/bin/env python3
"""Writes gradle/client-game-test-seconds.properties from the client game test logs of Check runs.

Each class's seconds run from its "Client game test started" line to the next one in the same
`output.log`, or to the last line of the log for the last class. Over several logs a class takes the
median of what it took. A class the entry point list names and no log reached keeps the seconds the
file already gives it.

    client-test-seconds.py <dir or output.log> ...   reads every output.log under each directory
    client-test-seconds.py --run <id> [--run <id>]   downloads the artifacts of those Check runs first
"""
import argparse
import json
import pathlib
import re
import statistics
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
SECONDS = ROOT / "gradle/client-game-test-seconds.properties"
MANIFEST = ROOT / "src/gametest/resources/fabric.mod.json"
REPOSITORY = "Mechazawa/bedbug"
STAMP = re.compile(r"^\[(\d\d):(\d\d):(\d\d)\]")
STARTED = re.compile(r"Client game test started: (\w+)")
HEADER = """# Seconds each client game test class takes on the Check workflow's runner (26.2, Mesa's
# software renderer), the median over the runs tools/ci/client-test-seconds.py read. The build
# shares the classes out between the clients by these numbers; a class missing here counts as the
# average. Write it again with that script after a change moves a class's time.
"""


def seconds_of(stamp):
    hours, minutes, seconds = (int(part) for part in stamp.groups())
    return hours * 3600 + minutes * 60 + seconds


def classes_in(log):
    stamps = [(STAMP.match(line), line) for line in log.read_text(errors="replace").splitlines()]
    stamps = [(seconds_of(stamp), line) for stamp, line in stamps if stamp]
    if not stamps:
        return {}
    starts = [(at, match.group(1)) for at, line in stamps for match in [STARTED.search(line)] if match]
    ends = [at for at, _ in starts[1:]] + [stamps[-1][0]]
    # A day boundary inside a run turns the clock back by a day.
    return {name: (end - start) % 86400 for (start, name), end in zip(starts, ends)}


def logs_under(paths):
    for path in map(pathlib.Path, paths):
        yield from [path] if path.is_file() else sorted(path.rglob("clientGameTest-*/output.log"))


def downloaded(runs, into):
    for run in runs:
        target = pathlib.Path(into) / run
        subprocess.run(["gh", "run", "download", run, "-R", REPOSITORY, "-D", str(target)], check=True)
        yield str(target)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("paths", nargs="*")
    parser.add_argument("--run", action="append", default=[])
    arguments = parser.parse_args()
    with tempfile.TemporaryDirectory() as scratch:
        logs = list(logs_under(arguments.paths + list(downloaded(arguments.run, scratch))))
        if not logs:
            sys.exit("no client game test output.log found")
        measured = {}
        for log in logs:
            for name, took in classes_in(log).items():
                measured.setdefault(name, []).append(took)

    listed = [entry.rsplit(".", 1)[-1]
              for entry in json.loads(MANIFEST.read_text())["entrypoints"]["fabric-client-gametest"]]
    kept = dict(line.split("=", 1) for line in SECONDS.read_text().splitlines()
                if "=" in line and not line.startswith("#"))
    lines = [f"{name}={round(statistics.median(measured[name]))}" if name in measured else f"{name}={kept[name]}"
             for name in sorted(listed) if name in measured or name in kept]
    SECONDS.write_text(HEADER + "\n".join(lines) + "\n")
    print(f"read {len(logs)} logs, {len(measured)} classes measured, wrote {SECONDS.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
