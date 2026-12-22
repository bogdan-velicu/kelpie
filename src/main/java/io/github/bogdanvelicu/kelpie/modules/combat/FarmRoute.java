package io.github.bogdanvelicu.kelpie.modules.combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The round a farm walks. Hypixel's mobs appear as a player comes up to their spot, and a spot needs about a minute
 * before it has one again, so standing and waiting brings few: this keeps going round the points where mobs turn up,
 * and tries the ground next to those. Points that stay empty are left out for a while, and a round too short for the
 * mobs to be back grows. Learned while farming and never saved, as the places differ between lobbies. Times are
 * milliseconds; knows nothing of Minecraft.
 */
final class FarmRoute {
    /** A point counts as visited from this close (blocks). */
    static final double VISIT = 6;
    /** Mobs this close (blocks) to a point are its mobs: they appear from about here. */
    static final double YIELD = 12;
    /** Ground this near (blocks) to the start or to where a mob was is worth a look. */
    static final double EXPLORE = 24;
    /** A point left less than this ago (ms) is passed over: a fight led the player past it. */
    static final long JUST_LEFT_MS = 20_000;
    /** A spot has a mob again after about this long (ms; measured on Automatons). */
    static final long RESPAWN_MS = 60_000;
    /** Visits in a row, a respawn apart, without a mob before a point is left out, and for how long (ms). */
    static final int EMPTY_VISITS = 3;
    static final long REST_MS = 300_000;
    /** Mobs seen this close (blocks) together are one place. */
    private static final double SAME_PLACE = 5;

    private static final class Point {
        final double[] at;
        long lastVisit = Long.MIN_VALUE / 2;
        long restUntil;
        int empty;

        Point(double[] at) {
            this.at = at;
        }
    }

    private final List<Point> points = new ArrayList<>();
    private final double[][] cost;
    private final double maxReach;
    private final List<double[]> mobs = new ArrayList<>();
    private double reach = EXPLORE;
    private List<Integer> loop = new ArrayList<>();
    private int current = -1;

    /**
     * @param places {x, y, z} of each point, the start first
     * @param cost   blocks walked between them, by index
     * @param radius how far the farm goes from its start
     */
    FarmRoute(List<double[]> places, double[][] cost, double radius) {
        places.forEach(p -> points.add(new Point(p)));
        this.cost = cost;
        this.maxReach = radius;
    }

    /** A mob of the farm is, or died, at this place. */
    void mobAt(double x, double y, double z) {
        double[] at = {x, y, z};
        if (mobs.stream().noneMatch(m -> distance(m, at) <= SAME_PLACE)) {
            mobs.add(at);
        }
        for (Point p : points) {
            if (distance(p.at, at) <= YIELD) {
                p.empty = 0;
                p.restUntil = 0;
            }
        }
    }

    /** The player is here now. */
    void playerAt(double x, double y, double z, long now) {
        double[] at = {x, y, z};
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            if (distance(p.at, at) > VISIT) {
                continue;
            }
            if (now - p.lastVisit > RESPAWN_MS && ++p.empty >= EMPTY_VISITS) {
                rest(p, now);
            }
            p.lastVisit = now;
            if (i == current) {
                current = -1;
            }
        }
    }

    /** There is no way to point {@code i} now. */
    void failed(int i, long now) {
        rest(points.get(i), now);
        if (i == current) {
            current = -1;
        }
    }

    private static void rest(Point p, long now) {
        p.restUntil = now + REST_MS;
        p.empty = 0;
    }

    /** The point to walk to now, or -1 when there is nowhere to go. It stays the same until the player gets there. */
    int next(long now) {
        if (current >= 0) {
            return current;
        }
        List<Integer> worth = worth(now);
        while (worth.isEmpty() && reach < maxReach) {
            reach += EXPLORE / 2;
            worth = worth(now);
        }
        if (worth.isEmpty()) {
            return -1;
        }
        fit(worth);
        int from = lastVisited();
        for (int k = 1; k <= loop.size(); k++) {
            int i = loop.get((from + k) % loop.size());
            if (now - points.get(i).lastVisit > JUST_LEFT_MS) {
                current = i;
                break;
            }
        }
        if (current < 0) {
            current = loop.get((from + 1) % loop.size());
        }
        if (now - points.get(current).lastVisit < RESPAWN_MS && reach < maxReach) {
            reach += EXPLORE / 2; // back before the mobs are: take in more ground
        }
        return current;
    }

    /** Where on the round the player was last. */
    private int lastVisited() {
        int from = 0;
        for (int i = 1; i < loop.size(); i++) {
            if (visit(i) > visit(from)) {
                from = i;
            }
        }
        return from;
    }

    private long visit(int loopIndex) {
        return points.get(loop.get(loopIndex)).lastVisit;
    }

    /** The points to go round: near the start or a mob, and not resting. */
    private List<Integer> worth(long now) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            if (p.restUntil <= now && (distance(p.at, points.get(0).at) <= reach
                    || mobs.stream().anyMatch(m -> distance(m, p.at) <= EXPLORE))) {
                out.add(i);
            }
        }
        return out;
    }

    /**
     * Brings the round to these points, each new one where it adds the least way. The rest keeps its order: laid out
     * anew at every change, a round never gets to its far side.
     */
    private void fit(List<Integer> worth) {
        loop.retainAll(worth);
        if (loop.size() < 3) {
            loop = round(worth);
            return;
        }
        for (int p : worth) {
            if (loop.contains(p)) {
                continue;
            }
            int best = 0;
            double least = Double.MAX_VALUE;
            for (int i = 0; i < loop.size(); i++) {
                int a = loop.get(i), b = loop.get((i + 1) % loop.size());
                double more = way(a, p) + way(p, b) - way(a, b);
                if (more < least) {
                    least = more;
                    best = i + 1;
                }
            }
            loop.add(best, p);
        }
    }

    /** A short way round all of them: nearest next, then crossings taken out (2-opt). */
    private List<Integer> round(List<Integer> of) {
        List<Integer> left = new ArrayList<>(of);
        List<Integer> out = new ArrayList<>();
        out.add(left.remove(0));
        while (!left.isEmpty()) {
            int last = out.get(out.size() - 1);
            int best = 0;
            for (int i = 1; i < left.size(); i++) {
                if (way(last, left.get(i)) < way(last, left.get(best))) {
                    best = i;
                }
            }
            out.add(left.remove(best));
        }
        int n = out.size();
        boolean better = true;
        for (int pass = 0; better && pass < 30; pass++) {
            better = false;
            for (int i = 0; i < n - 1; i++) {
                for (int j = i + 2; j < n; j++) {
                    int a = out.get(i), b = out.get(i + 1), c = out.get(j), d = out.get((j + 1) % n);
                    if (a != d && way(a, c) + way(b, d) < way(a, b) + way(c, d) - 1e-6) {
                        Collections.reverse(out.subList(i + 1, j + 1));
                        better = true;
                    }
                }
            }
        }
        return out;
    }

    /** Blocks walked between two points, whichever way is longer: the round may be walked both ways. */
    private double way(int a, int b) {
        return Math.max(cost[a][b], cost[b][a]);
    }

    /** Length of the round (blocks walked). */
    double length() {
        double sum = 0;
        for (int i = 0; i < loop.size(); i++) {
            sum += way(loop.get(i), loop.get((i + 1) % loop.size()));
        }
        return sum;
    }

    /** The points of the round, in walking order. */
    List<Integer> loop() {
        return loop;
    }

    double[] at(int i) {
        return points.get(i).at;
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
