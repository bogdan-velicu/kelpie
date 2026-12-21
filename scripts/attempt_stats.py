"""Sum up Kelpie's outcome records (the same summary as /kelpie stats), outside the game.

usage: python scripts/attempt_stats.py <Kelpie/attempts folder> [days] [--kind walk] [--failures]
"""
import datetime
import json
import pathlib
import statistics
import sys
from collections import Counter, defaultdict


def records(folder, days):
    today = datetime.date.today()
    for d in range(days - 1, -1, -1):
        f = pathlib.Path(folder) / f"attempts-{today - datetime.timedelta(days=d)}.jsonl"
        if f.exists():
            for line in f.read_text(encoding="utf-8").splitlines():
                try:
                    yield json.loads(line)
                except ValueError:
                    pass


def short(cause):
    return cause.split(":")[0].split(" (")[0].strip()


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 1
    days = int(argv[2]) if len(argv) > 2 and argv[2].isdigit() else 1
    kind_filter = argv[argv.index("--kind") + 1] if "--kind" in argv else None
    recs = [r for r in records(argv[1], days) if not kind_filter or r.get("kind") == kind_filter]
    if "--failures" in argv:
        for r in recs:
            if r.get("outcome") not in ("OK", "ABANDONED"):
                print(json.dumps(r))
        return 0
    by_kind = defaultdict(list)
    for r in recs:
        by_kind[r.get("kind", "?")].append(r)
    areas = Counter()
    for kind, rs in sorted(by_kind.items()):
        ok = sum(r["outcome"] == "OK" for r in rs)
        causes = Counter(short(r.get("cause", r["outcome"].lower())) for r in rs
                         if r["outcome"] not in ("OK", "ABANDONED"))
        areas.update(r["area"] for r in rs if r["outcome"] not in ("OK", "ABANDONED") and "area" in r)
        median = statistics.median(r.get("ms", 0) for r in rs) / 1000
        top = " | ".join(f"{c} x{n}" for c, n in causes.most_common(3))
        print(f"{kind} {len(rs)}, {round(100 * ok / len(rs))}% ok, median {median:.1f} s" + (f" | {top}" if top else ""))
    if areas:
        print("most failures: " + " ".join(f"{a} x{n}" for a, n in areas.most_common(3)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
