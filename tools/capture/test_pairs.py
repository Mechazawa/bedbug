"""Checks that a pair's scene file stands its clouds at the clock its Bedrock picture had.

    python3 -m unittest tools/capture/test_pairs.py
"""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pairs


def clock_line(pair: pairs.Pair, clocks: dict[str, int] | None = None) -> str:
    return next(line for line in pairs.java_lines([pair], clocks) if line.startswith("cloudclock "))


class CloudClockTest(unittest.TestCase):
    def pair(self, tag: str) -> pairs.Pair:
        return next(pair for pair in pairs.PAIRS if pair.tag == tag)

    def test_a_pair_carries_the_clock_fitted_on_its_bedrock_picture(self):
        self.assertEqual(clock_line(self.pair("17")), "cloudclock 25325")

    def test_a_pair_with_no_clock_keeps_its_clouds_at_a_whole_round(self):
        self.assertEqual(clock_line(self.pair("09")), "cloudclock 0")

    def test_a_recorded_clock_takes_the_place_of_the_fitted_one_and_wraps_at_a_round(self):
        sunrise = self.pair("17")
        with tempfile.TemporaryDirectory() as folder:
            (Path(folder) / pairs.CLOCKS).write_text(json.dumps({sunrise.name: pairs.CLOUD_ROUND + 1895}))
            self.assertEqual(clock_line(sunrise, pairs.recorded_clocks(Path(folder))), "cloudclock 1895")

    def test_a_folder_with_no_record_has_no_clocks(self):
        with tempfile.TemporaryDirectory() as folder:
            self.assertEqual(pairs.recorded_clocks(Path(folder)), {})


if __name__ == "__main__":
    unittest.main()
