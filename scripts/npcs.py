"""Builds src/main/resources/assets/kelpie/npcs.txt, where the NPCs of Hypixel SkyBlock stand, from the
NotEnoughUpdates item repository (MIT, https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO).

    python scripts/npcs.py <path of the repository> [--commit <sha>] [--out <file>]

The commit is read from the clone; give it with --commit for a copy without .git. The same commit always gives the
same file. NPCs without a position, and those whose position differs from player to player or lobby to lobby, are left
out: the mod learns those while you play.
"""
import argparse
import json
import re
import subprocess
import sys
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/kelpie/npcs.txt"
# Private islands and Gardens are laid out by their owners.
PERSONAL = {"dynamic", "garden"}
# The Crystal Hollows differ from lobby to lobby except for the Crystal Nucleus in the middle: min x, max x, min z, max z.
NUCLEUS = (463, 563, 463, 563)


def clean(name):
    """The name as it floats over the NPC: without colour codes, the "(NPC)" / "(Rift NPC)" at its end, and the number
    the repository tells several NPCs of one name apart with."""
    name = re.sub("§.", "", name)
    name = re.sub(r"\s*\((?:Rift )?NPC\)\s*$", "", name).strip()
    return re.sub(r"\s+\d+$", "", name)


def entry(item):
    """(island, name, x, y, z) of an NPC's item file, or None when it has no position that holds for everybody."""
    island = item.get("island")
    pos = [item.get(k) for k in "xyz"]
    name = clean(item.get("displayname", ""))
    if not island or not name or "|" in name or any(not isinstance(v, (int, float)) for v in pos):
        return None
    x, y, z = pos
    if (x, y, z) == (0, 0, 0) or not -64 <= y <= 320 or island in PERSONAL:
        return None
    if island == "crystal_hollows" and not (NUCLEUS[0] <= x <= NUCLEUS[1] and NUCLEUS[2] <= z <= NUCLEUS[3]):
        return None
    return island, name, x, y, z


def build(repo, commit):
    rows, dropped = [], []
    for f in sorted(Path(repo, "items").glob("*_NPC.json")):
        item = json.loads(f.read_text(encoding="utf-8"))
        row = entry(item)
        if row:
            rows.append(row)
        else:
            dropped.append(clean(item.get("displayname", f.stem)))
    rows.sort()
    print(f"{len(rows)} NPCs, {len(dropped)} left out: {', '.join(sorted(dropped))}", file=sys.stderr)
    head = ["# Where NPCs stand: island|x|y|z|name. Made by scripts/npcs.py, do not edit.",
            "# Source: NotEnoughUpdates-REPO (MIT, Copyright (c) 2020 Moulberry), commit " + commit]
    return "\n".join(head + [f"{i}|{x}|{y}|{z}|{n}" for i, n, x, y, z in rows]) + "\n"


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
    a.out.write_text(build(a.repo, commit), encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
