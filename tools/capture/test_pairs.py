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

    def test_a_shot_of_a_busy_run_counts_the_ticks_since_the_world_opened(self):
        self.assertEqual(pairs.cloud_clock(10.0, [50.0, 130.0, 200.0], 215.0), 4100)

    def test_a_shot_long_after_the_last_input_has_no_clock(self):
        self.assertIsNone(pairs.cloud_clock(0.0, [40.0, 70.0], 967.0))

    def test_a_pause_earlier_in_the_run_leaves_later_shots_with_no_clock(self):
        self.assertIsNone(pairs.cloud_clock(0.0, [40.0, 940.0, 970.0], 985.0))

    def test_inputs_before_the_world_opened_do_not_count(self):
        self.assertEqual(pairs.cloud_clock(200.0, [1.0, 240.0], 255.0), 1100)


if __name__ == "__main__":
    unittest.main()
