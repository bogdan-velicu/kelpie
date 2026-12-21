"""Sum up recordings made with /kelpie record: kills and items per hour, and where mobs spawn. See docs/RECORDING.md.

usage: python scripts/recording_stats.py <recording.jsonl or folder>... [--mob Automaton] [--bazaar]

  --mob <name>  only this mob
  --bazaar      ask Hypixel's public Bazaar API what the items are worth
"""
import json
import math
import pathlib
import re
import statistics
import sys
import urllib.request
from collections import Counter, defaultdict

BAZAAR = "https://api.hypixel.net/v2/skyblock/bazaar"
# Two sightings this close together (blocks) are the same spawn spot.
SPOT_RADIUS = 5.0


def read(path):
    """The lines of one recording; a line cut off by a crash is left out."""
    out = []
    for line in pathlib.Path(path).read_text(encoding="utf-8").splitlines():
        try:
            out.append(json.loads(line))
        except ValueError:
            pass
    return out


def item_key(name):
    """One key for an item whether it came as an id (FTX_3070) or as a name (FTX 3070)."""
    return re.sub(r"[^A-Z0-9]+", "_", name.removeprefix("minecraft:").upper()).strip("_")


def hours(recording):
    return max((e["t"] for e in recording), default=0) / 3_600_000


def distance(a, b):
    return math.dist((a["x"], a["y"], a["z"]), (b["x"], b["y"], b["z"]))


def mobs(recording, name=None):
    """Every mob seen, as (its "mob" line, its "gone" line or None)."""
    seen = {}
    out = []
    for e in recording:
        if e["event"] == "mob" and (name is None or e["name"] == name):
            seen[e["id"]] = len(out)
            out.append((e, None))
        elif e["event"] == "gone" and e["id"] in seen:
            i = seen.pop(e["id"])
            out[i] = (out[i][0], e)
    return out


def spots(recordings, name=None):
    """Spawn spots, the most used first. A mob counts where it was first seen, so a mob that had walked is a little off."""
    found = []
    for number, recording in enumerate(recordings):
        for mob, gone in mobs(recording, name):
            near = [s for s in found if s["name"] == mob["name"] and distance(s, mob) <= SPOT_RADIUS]
            if near:
                spot = min(near, key=lambda s: distance(s, mob))
            else:
                spot = {"name": mob["name"], "x": mob["x"], "y": mob["y"], "z": mob["z"], "seen": 0, "files": set(),
                        "lives": defaultdict(list)}
                found.append(spot)
            spot["seen"] += 1
            spot["files"].add(number)
            died = gone["t"] if gone and gone["died"] else None
            spot["lives"][number].append((mob["t"], died))
    for spot in found:
        waits = []
        for lives in spot["lives"].values():
            for (_, died), (born, _) in zip(lives, lives[1:]):
                if died is not None and born > died:
                    waits.append((born - died) / 1000)
        spot["respawn"] = statistics.median(waits) if waits else None
    return sorted(found, key=lambda s: -s["seen"])


def items(recordings):
    """Item key to count gained, from the inventory and the sacks."""
    out = Counter()
    for recording in recordings:
        for e in recording:
            if e["event"] in ("item", "sack") and e["count"] > 0:
                out[item_key(e["item"])] += e["count"]
    return out


def bazaar():
    """Item key to (sold instantly, sold with an offer), coins each before tax."""
    with urllib.request.urlopen(BAZAAR, timeout=20) as r:
        products = json.load(r)["products"]
    return {k: (p["quick_status"]["sellPrice"], p["quick_status"]["buyPrice"]) for k, p in products.items()}


def report(recordings, name=None, prices=None):
    total = sum(hours(r) for r in recordings)
    if total == 0:
        return ["nothing recorded"]
    out = [f"{len(recordings)} recording(s), {total * 60:.0f} min"]
    died = Counter()
    seen = Counter()
    for recording in recordings:
        for mob, gone in mobs(recording, name):
            seen[mob["name"]] += 1
            died[mob["name"]] += bool(gone and gone["died"])
    out += ["", "mobs: seen, died, died per hour"]
    out += [f"  {m}: {n}, {died[m]}, {died[m] / total:.0f}" for m, n in seen.most_common()]
    out += ["", "items: gained, per hour" + (", coins per hour sold instantly / with offers" if prices else "")]
    worth = [0.0, 0.0]
    for item, n in items(recordings).most_common():
        line = f"  {item}: {n}, {n / total:.1f}"
        if prices and item in prices:
            coins = [n / total * p for p in prices[item]]
            worth = [a + b for a, b in zip(worth, coins)]
            line += f", {coins[0]:,.0f} / {coins[1]:,.0f}"
        out.append(line)
    if prices:
        out.append(f"  together: {worth[0]:,.0f} / {worth[1]:,.0f} coins per hour, before tax; items without a price are left out")
    out += ["", f"spawn spots (within {SPOT_RADIUS:.0f} blocks): times seen, recordings, median respawn"]
    for s in spots(recordings, name):
        respawn = f"{s['respawn']:.0f} s" if s["respawn"] is not None else "?"
        out.append(f"  {s['name']} at {s['x']:.0f} {s['y']:.0f} {s['z']:.0f}: {s['seen']}, {len(s['files'])}, {respawn}")
    return out


def main(argv):
    name = None
    if "--mob" in argv:
        i = argv.index("--mob")
        if i + 1 >= len(argv):
            print(__doc__)
            return 1
        name = argv[i + 1]
        argv = argv[:i] + argv[i + 2:]
    files = []
    for a in argv[1:]:
        if a != "--bazaar":
            p = pathlib.Path(a)
            files += sorted(p.glob("*.jsonl")) if p.is_dir() else [p]
    if not files:
        print(__doc__)
        return 1
    print("\n".join(report([read(f) for f in files], name, bazaar() if "--bazaar" in argv else None)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
