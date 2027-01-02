"""Tests for maps.py. Run: python3 -m unittest discover -s scripts -p "test_*.py" """
import unittest

import maps


def node(pos, links, *tags):
    return {"Position": pos, "Neighbours": links, "Tags": list(tags)}


class Rows(unittest.TestCase):
    def test_links_are_line_numbers_and_costs_only_where_longer(self):
        g = {"4": node("0.0:70.0:0.0", {"10": 5.0, "99": 3.0}), "10": node("5.0:70.0:0.0", {"4": 9.4})}
        self.assertEqual(maps.rows(g, 0), ["0 69 0 1", "5 69 0 0:9"])
        self.assertEqual(maps.rows(g, 7), ["0 69 0 8", "5 69 0 7:9"])

    def test_leaves_out_what_nobody_walks(self):
        pad = {"1": node("0:70:0", {"2": 20.0}, "teleport_pad"), "2": node("20:70:0", {"1": 20.0})}
        self.assertEqual(maps.rows(pad, 0), ["0 69 0", "20 69 0"])
        launch = {"1": node("0:70:0", {"2": 40.0}), "2": node("40:70:0", {})}
        self.assertEqual(maps.rows(launch, 0), ["0 69 0", "40 69 0"])
        drop = {"1": node("0:110:0", {"2": 40.0}), "2": node("3:70:0", {})}
        self.assertEqual(maps.rows(drop, 0), ["0 109 0 1", "3 69 0"])


if __name__ == "__main__":
    unittest.main()
