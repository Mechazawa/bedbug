#!/usr/bin/env python3
"""The release gate on the Bedrock pairs: has any scene moved further from Bedrock than it stood?

Shoots the Java half of every pair that has a Bedrock picture from the current checkout, in a copy of a
saved world, as a player with Vibrant Visuals sees the game (no add-on, Mojang's own files); a pair naming
an add-on (`Pair.addon`) is shot in a run of its own with that add-on installed. Each frame is
compared with the Bedrock picture the baseline was measured against (its SHA-256 is kept with the pair;
a pair the baseline does not name takes the newest picture under `scratchpad/pairs/*/bedrock/`), cut to Java's
shape as `bedrock_pair.py compare` cuts it, region by region. The Java less Bedrock means are compared with
`tools/capture/pair_baseline.json`, which holds numbers only. The gate fails when a pair's largest
difference from Bedrock grew by more than `--limit`.

    python3 tools/capture/pair_gate.py --world scratchpad/release-capture/v1.8.2/world
    python3 tools/capture/pair_gate.py --world <world> --update-baseline     # writes the baseline from this run
    python3 tools/capture/pair_gate.py --skip-shoot --out <earlier run>      # compare frames already shot

The run takes about 45 minutes. Bedrock's pictures stay in the scratchpad and are never committed.
"""

from __future__ import annotations

import argparse
import datetime
import hashlib
import json
import shutil
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
# The main checkout's scratchpad, where the Bedrock pictures are kept, also when this runs in a worktree.
SCRATCH = Path(subprocess.run(["git", "rev-parse", "--path-format=absolute", "--git-common-dir"], cwd=ROOT,
                              capture_output=True, text=True, check=True).stdout.strip()).parent / "scratchpad"
sys.path.insert(0, str(HERE))

import pairs
from bedrock_pair import measure
from capture import REGIONS, table

BASELINE = HERE / "pair_baseline.json"
NOTICED = 2

# Pairs shot for looking at that the gate does not hold to light, each with its reason.
EXCLUDED = {"04": "each edition places its own trees, so the frame measures trees and not light"}


def digest(file: Path) -> str:
    return hashlib.sha256(file.read_bytes()).hexdigest()[:16]


def bedrock_picture(name: str, baseline: dict) -> Path | None:
    """The picture the baseline was measured against, else the newest one; a copy made later never stands in."""
    found = list((SCRATCH / "pairs").glob(f"*/bedrock/{name}.png"))
    wanted = baseline.get(name, {}).get("bedrock")
    if wanted:
        return next((file for file in found if digest(file) == wanted), None)
    return max(found, key=lambda file: file.stat().st_mtime, default=None)


def shoot(arguments, out: Path, chosen: list[pairs.Pair], baseline: dict) -> None:
    world, nothing = out / "world", out / "no-addons"
    if world.exists():
        shutil.rmtree(world)
    shutil.copytree(arguments.world, world)
    nothing.mkdir(exist_ok=True)
    # Each pair's clouds stand where Bedrock's stood in the picture it is compared with.
    clocks = {}
    for pair in chosen:
        recorded = pairs.recorded_clocks(bedrock_picture(pair.name, baseline).parent)
        if pair.name in recorded:
            clocks[pair.name] = recorded[pair.name]
    (out / "clocks.json").write_text(json.dumps(clocks, indent=1, sort_keys=True) + "\n")
    command = [sys.executable, str(HERE / "bedrock_pair.py"), "java", "--out", str(out), "--world", str(world),
               "--clocks", str(out / "clocks.json"),
               "--addons", str(nothing), "--bedrock-defaults", "--version", arguments.version,
               "--only", ",".join(pair.tag for pair in chosen)]
    if subprocess.run(command, cwd=ROOT).returncode != 0:
        sys.exit("pair_gate: the Java capture failed")


def differences(out: Path, chosen: list[pairs.Pair], baseline: dict) -> tuple[dict[str, dict], list[str]]:
    """Java less Bedrock per pair, per region and channel, and the pairs that could not be measured."""
    side = out / "side"
    side.mkdir(exist_ok=True)
    found, missing = {}, []
    for pair in chosen:
        java_file = out / "java" / f"{pair.name}.png"
        if not java_file.exists():
            missing.append(f"{pair.name}: no Java picture")
            continue
        bedrock_file = bedrock_picture(pair.name, baseline)
        if bedrock_file is None:
            missing.append(f"{pair.name}: the Bedrock picture the baseline names is gone")
            continue
        _, _, java_means, bedrock_means = measure(java_file, bedrock_file, side / f"{pair.name}-bedrock-matched.png")
        found[pair.name] = {name: [now - then for now, then in zip(java_means.regions[name], bedrock_means.regions[name])]
                            for name, _, _ in REGIONS} | {"bedrock": digest(bedrock_file)}
    return found, missing


def largest(regions: dict[str, list[int]]) -> int:
    return max(abs(value) for values in regions.values() if isinstance(values, list) for value in values)


def best_of(entry: dict) -> int:
    """The smallest largest difference the pair has reached against its Bedrock picture."""
    return entry.get("best", largest(entry))


def report(found: dict, baseline: dict, limit: int, drift: int) -> list[str]:
    """Prints the table and returns the pairs that moved further than the limit since the baseline, or
    further than the drift limit since the best the pair has reached, which steps too small to fail one
    release add up to."""
    rows, failed = [], []
    for name, regions in found.items():
        now = largest(regions)
        before = baseline.get(name)
        if before is None:
            rows.append([name, "-", "-", str(now), "-", "new"])
            continue
        was, best = largest(before), best_of(before)
        delta = now - was
        status = ("FAILED" if delta > limit or now - best > drift else "further" if delta >= NOTICED
                  else "closer" if delta <= -NOTICED else "same")
        if status == "FAILED":
            failed.append(name)
        rows.append([name, str(best), str(was), str(now), f"{delta:+d}", status])
    order = {"FAILED": 0, "further": 1, "new": 2, "same": 3, "closer": 4}
    rows.sort(key=lambda row: (order[row[5]], row[0]))
    print(table(["pair", "best", "baseline", "now", "change", "status"], rows))
    return failed


def main() -> int:
    parser = argparse.ArgumentParser(description=(__doc__ or "").split("\n\n")[0],
                                     formatter_class=argparse.RawDescriptionHelpFormatter, epilog=__doc__)
    parser.add_argument("--world", type=Path, help="a saved Java world; the run takes pictures in a copy of it")
    parser.add_argument("--out", type=Path, help="default scratchpad/pairs/gate-<date>")
    parser.add_argument("--only", help="pair tags, comma separated, such as 04,06")
    parser.add_argument("--limit", type=int, default=4, help="the most a pair's largest difference may grow (default 4)")
    parser.add_argument("--drift", type=int, default=6,
                        help="the most a pair's largest difference may stand over the best it reached (default 6)")
    parser.add_argument("--version", default="26.2")
    parser.add_argument("--baseline", type=Path, default=BASELINE)
    parser.add_argument("--update-baseline", action="store_true", help="write the baseline from this run")
    parser.add_argument("--skip-shoot", action="store_true", help="compare the frames already under --out/java")
    arguments = parser.parse_args()
    if not arguments.skip_shoot and not arguments.world:
        parser.error("--world is required unless --skip-shoot is given")

    out = (arguments.out or SCRATCH / "pairs" / f"gate-{datetime.date.today().isoformat()}").resolve()
    out.mkdir(parents=True, exist_ok=True)
    wanted = arguments.only.split(",") if arguments.only else None
    baseline = json.loads(arguments.baseline.read_text()) if arguments.baseline.exists() else {}
    chosen = [pair for pair in pairs.PAIRS if (wanted is None or pair.tag in wanted) and pair.tag not in EXCLUDED and bedrock_picture(pair.name, baseline)]
    if not chosen:
        sys.exit("pair_gate: no pair has a Bedrock picture under scratchpad/pairs/*/bedrock/")
    if not arguments.skip_shoot:
        shoot(arguments, out, chosen, baseline)

    found, missing = differences(out, chosen, baseline)
    for note in missing:
        print(note)
    if arguments.update_baseline:
        for name, regions in found.items():
            before = baseline.get(name)
            same_picture = before is not None and before.get("bedrock") == regions["bedrock"]
            regions["best"] = min(best_of(before), largest(regions)) if same_picture else largest(regions)
            baseline[name] = regions
        arguments.baseline.write_text(json.dumps(baseline, indent=1, sort_keys=True) + "\n")
        print(table(["pair", "all", "top", "mid", "low", "largest"],
                    [[name] + ["%+d/%+d/%+d" % tuple(regions[region]) for region, _, _ in REGIONS] + [str(largest(regions))]
                     for name, regions in found.items()]))
        print(f"pair_gate: wrote {arguments.baseline}")
        return 1 if missing else 0
    failed = report(found, baseline, arguments.limit, arguments.drift)
    unshot = sorted(set(baseline) - set(found)) if wanted is None else []
    if unshot:
        print("In the baseline and not shot: " + ", ".join(unshot))
    if failed or missing:
        print("pair_gate: FAILED: " + ", ".join(failed + [note.split(":")[0] for note in missing]))
        return 1
    print("pair_gate: passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
