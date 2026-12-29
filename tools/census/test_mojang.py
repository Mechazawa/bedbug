"""Checks the reader of Mojang's lenient JSON.

    python3 -m unittest tools/census/test_mojang.py
"""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from mojang import lenient_text  # noqa: E402


class LenientTextTest(unittest.TestCase):
    def test_comments_and_trailing_commas_are_dropped(self):
        self.assertEqual(lenient_text('{"a": [1, 2, /* two */ ], // the list\n}'), {"a": [1, 2]})

    def test_a_string_keeps_what_looks_like_a_trailing_comma(self):
        self.assertEqual(lenient_text('{"a": "x, }", "b": "// y, ]",}'), {"a": "x, }", "b": "// y, ]"})


if __name__ == "__main__":
    unittest.main()
