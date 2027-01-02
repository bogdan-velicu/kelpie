"""Builds src/main/resources/assets/kelpie/maps/*.map, the ways people walk on each island of Hypixel SkyBlock, from the
SkyHanni repository of constants (MIT, https://github.com/SkyHanniStudios/SkyHanni-REPO).

    python scripts/maps.py <path of the repository> [--commit <sha>] [--out <folder>]

The commit is read from the clone; give it with --commit for a copy without .git. The same commit always gives the
same files. Links nobody walks (teleport pads, launch pads) are left out, and so is the Crystal Hollows, which is laid
out differently in every lobby.
"""
import argparse
import json
import math
import subprocess
import sys
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/kelpie/maps"
# Our island id: the source's files. The Glacite Tunnels are part of the Dwarven Mines.
ISLANDS = {
    "hub": ["HUB"], "foraging_1": ["THE_PARK"], "foraging_2": ["GALATEA"], "foraging_3": ["TORRHUS_CANYON"],
    "farming_1": ["THE_FARMING_ISLANDS"], "mining_1": ["GOLD_MINES"], "mining_2": ["DEEP_CAVERNS"],
    "mining_3": ["DWARVEN_MINES", "GLACITE_TUNNELS"], "combat_1": ["SPIDER_DEN"], "combat_3": ["THE_END"],
    "crimson_isle": ["CRIMSON_ISLE"], "dungeon_hub": ["DUNGEON_HUB"], "fishing_1": ["BACKWATER_BAYOU"],
    "lotus_atoll": ["LOTUS_ATOLL"], "winter": ["WINTER"], "safari": ["SAFARI"], "rift": ["THE_RIFT"],
}
# Links longer than this are never walks; one-way ones, unless they are drops, and those of teleport pads much sooner.
MAX_LINK = 75
MAX_ONE_WAY = 25
MAX_PAD = 12


def position(node):
    """The block the feet are in: the source has the one above."""
    x, y, z = (int(float(v)) for v in node["Position"].split(":"))
    return x, y - 1, z


def walkable(a, b, both_ways, pad):
    length = math.dist(a, b)
    flat = math.hypot(a[0] - b[0], a[2] - b[2])
    return length <= MAX_LINK and (both_ways or flat <= MAX_ONE_WAY) and (not pad or length <= MAX_PAD)


def rows(graph, first):
    """One line per node, "x y z link link ...": a link is the number of another line (from 0), with ":cost" after it
    where the way is longer than the straight line."""
    ids = sorted(graph, key=int)
    number = {i: first + n for n, i in enumerate(ids)}
    out = []
    for i in ids:
        a = position(graph[i])
        links = []
        for j, cost in sorted(graph[i].get("Neighbours", {}).items(), key=lambda e: int(e[0])):
            if j not in graph:
                continue
            b = position(graph[j])
            pad = any("teleport_pad" in graph[k].get("Tags", []) for k in (i, j))
            if walkable(a, b, i in graph[j].get("Neighbours", {}), pad):
                links.append(f"{number[j]}:{round(cost)}" if cost > math.dist(a, b) + 1 else str(number[j]))
        out.append(" ".join([*map(str, a), *links]))
    return out


def build(repo, commit):
    files = {}
    for island, sources in ISLANDS.items():
        lines = []
        for s in sources:
            graph = json.loads(Path(repo, "constants/island_graphs", s + ".json").read_text(encoding="utf-8"))
            lines += rows(graph, len(lines))
        head = ["# Ways on this island: x y z link[:cost] ... Made by scripts/maps.py, do not edit.",
                "# Source: SkyHanni-REPO (MIT, Copyright (c) 2022 hannibal2), commit " + commit]
        files[island] = "\n".join(head + lines) + "\n"
    return files


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("repo", type=Path)
    p.add_argument("--commit")
    p.add_argument("--out", type=Path, default=OUT)
    a = p.parse_args()
    commit = a.commit
    if not commit:
        if not Path(a.repo, ".git").exists():
            sys.exit("no .git in there: say which commit it is with --commit")
        commit = subprocess.run(["git", "-C", str(a.repo), "rev-parse", "HEAD"], check=True, capture_output=True,
                                text=True).stdout.strip()
    a.out.mkdir(parents=True, exist_ok=True)
    for island, text in build(a.repo, commit).items():
        Path(a.out, island + ".map").write_text(text, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
