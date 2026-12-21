"""Tests for npcs.py. Run: python3 -m unittest discover -s scripts -p "test_*.py" """
import json
import tempfile
import unittest
from pathlib import Path

import npcs


def item(name, **more):
    return {"displayname": name, "internalname": "X_NPC", **more}


class Clean(unittest.TestCase):
    def test_colours_and_tags(self):
        self.assertEqual(npcs.clean("§dJerry (Rift NPC)"), "Jerry")
        self.assertEqual(npcs.clean("§9Thomas Pickson Jr. (NPC)"), "Thomas Pickson Jr.")
        self.assertEqual(npcs.clean("§9\"Hunter\" Tobias (NPC)"), "\"Hunter\" Tobias")
        self.assertEqual(npcs.clean("  §l§9Sor'Hen  "), "Sor'Hen")
        self.assertEqual(npcs.clean("§5Argofay Trafficker 4 (Rift NPC)"), "Argofay Trafficker")
        self.assertEqual(npcs.clean("§5Argofay Threebrother 1"), "Argofay Threebrother")


class Usable(unittest.TestCase):
    def test_keeps_a_plain_position(self):
        self.assertEqual(npcs.entry(item("§9Kat (NPC)", island="hub", x=10, y=72, z=-54)), ("hub", "Kat", 10, 72, -54))

    def test_drops_what_has_no_fixed_position(self):
        for d in (item("A (NPC)", island="hub"), item("A (NPC)", x=1, y=2, z=3),
                  item("A (NPC)", island="hub", x=0, y=0, z=0), item("A (NPC)", island="hub", x=1, y=900, z=3),
                  item("A (NPC)", island="garden", x=-6, y=73, z=-25), item("A (NPC)", island="dynamic", x=1, y=72, z=3),
                  item("Chunk (NPC)", island="crystal_hollows", x=797, y=128, z=708)):
            self.assertIsNone(npcs.entry(d), d)

    def test_the_crystal_nucleus_is_the_same_in_every_lobby(self):
        self.assertIsNotNone(npcs.entry(item("Gemma (NPC)", island="crystal_hollows", x=475, y=106, z=513)))


class Output(unittest.TestCase):
    def test_sorted_and_the_same_every_time(self):
        with tempfile.TemporaryDirectory() as d:
            items = Path(d, "items")
            items.mkdir()
            for i, (name, x) in enumerate((("§9Zog (NPC)", 5), ("§9Bea (NPC)", 7), ("§9Bea (NPC)", 2))):
                Path(items, f"{i}_NPC.json").write_text(
                    json.dumps(item(name, island="hub", x=x, y=70, z=1)), encoding="utf-8")
            Path(items, "SWORD.json").write_text("{}", encoding="utf-8")
            text = npcs.build(Path(d), "abc")
            self.assertEqual([l for l in text.splitlines() if not l.startswith("#")],
                             ["hub|2|70|1|Bea", "hub|7|70|1|Bea", "hub|5|70|1|Zog"])
            self.assertIn("commit abc", text)
            self.assertEqual(text, npcs.build(Path(d), "abc"))


if __name__ == "__main__":
    unittest.main()
