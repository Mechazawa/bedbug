"""Checks that the kept world `prepare` puts in the game is the one the world list shows first.

    python3 -m unittest tools/capture/test_bedrock_pair.py
"""

from __future__ import annotations

import struct
import sys
import tempfile
import time
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from bedrock_pair import BedrockInstall, LevelDat, Nbt


class KeptWorldTest(unittest.TestCase):
    def test_the_copied_world_is_stamped_as_played_now_and_the_kept_one_is_left_alone(self):
        with tempfile.TemporaryDirectory() as folder:
            kept = Path(folder) / "kept"
            kept.mkdir()
            body = Nbt.write({"LevelName": (Nbt.STRING, "Bedbug pairs 12345"), "LastPlayed": (Nbt.LONG, 1000)})
            original = struct.pack("<ii", 10, len(body)) + body
            (kept / "level.dat").write_bytes(original)
            started = int(time.time())

            world = BedrockInstall(Path(folder) / "game").copy_world(kept)

            level = LevelDat.read(world / "level.dat")
            self.assertGreaterEqual(level.tags["LastPlayed"][1], started)
            self.assertEqual(level.tags["LevelName"], (Nbt.STRING, "Bedbug pairs 12345"))
            self.assertEqual(level.storage, 10)
            self.assertEqual(struct.unpack_from("<i", (world / "level.dat").read_bytes(), 4)[0],
                             len((world / "level.dat").read_bytes()) - 8)
            self.assertEqual((kept / "level.dat").read_bytes(), original)


if __name__ == "__main__":
    unittest.main()
