import json
import pathlib
import tempfile
import unittest

from recording_stats import item_key, items, mobs, read, report, spots

HOUR = 3_600_000


def mob(t, id, x, name="Automaton"):
    return {"t": t, "event": "mob", "id": id, "name": name, "level": 67, "health": 15000, "max": 15000,
            "type": "iron_golem", "x": x, "y": 100.0, "z": 0.0, "distance": 10.0}


def gone(t, id, x, died=True):
    return {"t": t, "event": "gone", "id": id, "died": died, "health": 0, "x": x, "y": 100.0, "z": 0.0, "distance": 3.0}


class RecordingStatsTest(unittest.TestCase):
    def test_pairs_a_mob_with_its_end(self):
        pairs = mobs([mob(0, 1, 0), mob(0, 2, 50), gone(1000, 1, 0)])
        self.assertEqual([True, None], [g and g["died"] for _, g in pairs])

    def test_an_entity_id_can_come_back(self):
        pairs = mobs([mob(0, 1, 0), gone(1000, 1, 0), mob(2000, 1, 50), gone(3000, 1, 50, died=False)])
        self.assertEqual([True, False], [g["died"] for _, g in pairs])

    def test_spots_and_respawn(self):
        first = [mob(0, 1, 0), gone(1000, 1, 3), mob(21_000, 2, 2), gone(22_000, 2, 2), mob(0, 3, 50)]
        second = [mob(0, 9, 1)]
        busy, quiet = spots([first, second])
        self.assertEqual((3, {0, 1}, 20), (busy["seen"], busy["files"], busy["respawn"]))
        self.assertEqual((1, None), (quiet["seen"], quiet["respawn"]))

    def test_a_mob_left_behind_says_nothing_about_respawning(self):
        self.assertIsNone(spots([[mob(0, 1, 0), gone(1000, 1, 0, died=False), mob(9000, 2, 0)]])[0]["respawn"])

    def test_items_from_inventory_and_sacks_add_up(self):
        got = items([[{"t": 0, "event": "item", "item": "FTX_3070", "count": 1},
                      {"t": 1, "event": "sack", "item": "FTX 3070", "count": 2},
                      {"t": 2, "event": "sack", "item": "Hard Stone", "count": -64}]])
        self.assertEqual({"FTX_3070": 3}, dict(got))
        self.assertEqual("COAL", item_key("minecraft:coal"))

    def test_report_counts_per_hour(self):
        r = [mob(0, 1, 0), gone(1000, 1, 0), mob(0, 2, 50, "Goblin"),
             {"t": 5, "event": "sack", "item": "Control Switch", "count": 4},
             {"t": HOUR // 2, "event": "stop", "why": "stopped"}]
        text = "\n".join(report([r], prices={"CONTROL_SWITCH": (10.0, 20.0)}))
        self.assertIn("1 recording(s), 30 min", text)
        self.assertIn("Automaton: 1, 1, 2", text)
        self.assertIn("CONTROL_SWITCH: 4, 8.0, 80 / 160", text)
        self.assertNotIn("Goblin", "\n".join(report([r], name="Automaton")))

    def test_a_cut_off_line_is_left_out(self):
        with tempfile.TemporaryDirectory() as d:
            f = pathlib.Path(d) / "a.jsonl"
            f.write_text(json.dumps(mob(0, 1, 0)) + '\n{"t": 5, "eve', encoding="utf-8")
            self.assertEqual(1, len(read(f)))

    def test_nothing_recorded(self):
        self.assertEqual(["nothing recorded"], report([[]]))


if __name__ == "__main__":
    unittest.main()
