package io.github.bogdanvelicu.kelpie.modules.combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The round a farm walks. Hypixel's mobs appear as a player comes up to their spot, and a spot needs about a minute
 * before it has one again, so standing and waiting brings few: this keeps going round the points where mobs turn up,
 * and tries the ground next to those. Points that stay empty are left out for a while, and a round too short for the
 * mobs to be back grows.
 *
 * <p>Each floor has its own round, as climbing takes longer than anything else: another floor's is only begun after a
 * lap, once this floor has no more ground to take in (or no mobs), and when more mobs should be back there for the way.
 * Learned while farming and never saved, as the places differ between lobbies. Times are milliseconds; knows nothing of
 * Minecraft.
 */
public final class FarmRoute {
    /** A point counts as visited from this close (blocks). */
    static final double VISIT = 6;
    /** Mobs this close (blocks) to a point are its mobs: they appear from about here. */
    static final double YIELD = 12;
    /** Ground this near (blocks) to where the floor was entered or to where a mob was is worth a look. */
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
    /** Points this near (blocks walked) and this level (blocks up or down) are on one floor. */
    static final double FLOOR_LINK = 20, FLOOR_STEP = 2.5;
    /** Fewer points than this are no floor but stairs or a ledge: part of the floor nearest to them. */
    static final int MIN_FLOOR = 4;

    private static final class Point {
        final double[] at;
        long lastVisit = Long.MIN_VALUE / 2;
        long restUntil;
        int empty;
        boolean mobs;

        Point(double[] at) {
            this.at = at;
        }

        /** 1 with mobs, and before the first look, so that every floor gets one; much less after each look at nothing. */
        double worth() {
            return mobs ? 1 : 0.35 / (empty * empty + 0.35);
        }
    }

    /** One floor's round. */
    private static final class Floor {
        final List<Integer> points = new ArrayList<>();
        List<Integer> loop = new ArrayList<>();
        /** The point it was entered at, and how far around that (blocks walked) its round goes. */
        int entry = -1;
        double reach = EXPLORE;
    }

    private record Mob(double[] at, int floor) {
    }

    private final List<Point> points = new ArrayList<>();
    private final double[][] cost;
    private final int[] floorOf;
    private final List<Floor> floors = new ArrayList<>();
    private final List<Mob> mobs = new ArrayList<>();
    private int floor = -1;
    private int current = -1;
    private long lapStart;
    private boolean mobsThisLap;

    /**
     * @param places {x, y, z} of each point, the start first
     * @param cost   blocks walked between them, by index
     */
    public FarmRoute(List<double[]> places, double[][] cost) {
        places.forEach(p -> points.add(new Point(p)));
        this.cost = cost;
        floorOf = floors(places, cost);
        for (int i = 0; i < floorOf.length; i++) {
            while (floors.size() <= floorOf[i]) {
                floors.add(new Floor());
            }
            floors.get(floorOf[i]).points.add(i);
        }
    }

    /** The floor of each point, numbered from 0 in the order of the points. */
    static int[] floors(List<double[]> places, double[][] cost) {
        int n = places.size();
        int[] of = new int[n];
        for (int i = 0; i < n; i++) {
            of[i] = i;
        }
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < i; j++) {
                if (Math.max(cost[i][j], cost[j][i]) <= FLOOR_LINK && Math.abs(places.get(i)[1] - places.get(j)[1]) <= FLOOR_STEP) {
                    join(of, of[i], of[j]);
                }
            }
        }
        while (true) {
            int[] size = new int[n];
            for (int f : of) {
                size[f]++;
            }
            int from = -1;
            int to = -1;
            double least = Double.POSITIVE_INFINITY;
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    if (size[of[i]] < MIN_FLOOR && of[i] != of[j] && Math.max(cost[i][j], cost[j][i]) < least) {
                        least = Math.max(cost[i][j], cost[j][i]);
                        from = of[i];
                        to = of[j];
                    }
                }
            }
            if (from < 0) {
                break;
            }
            join(of, from, to);
        }
        int[] number = new int[n];
        java.util.Arrays.fill(number, -1);
        int next = 0;
        for (int i = 0; i < n; i++) {
            if (number[of[i]] < 0) {
                number[of[i]] = next++;
            }
            of[i] = number[of[i]];
        }
        return of;
    }

    private static void join(int[] of, int from, int to) {
        for (int i = 0; i < of.length; i++) {
            if (of[i] == from) {
                of[i] = to;
            }
        }
    }

    /** A mob of the farm is at this place. */
    public void mobAt(double x, double y, double z) {
        if (points.isEmpty()) {
            return;
        }
        double[] at = {x, y, z};
        int nearest = 0;
        for (int i = 1; i < points.size(); i++) {
            if (levelled(i, at) < levelled(nearest, at)) {
                nearest = i;
            }
        }
        int on = floorOf[nearest];
        if (on == floor) {
            mobsThisLap = true;
        }
        if (mobs.stream().noneMatch(m -> distance(m.at, at) <= SAME_PLACE)) {
            mobs.add(new Mob(at, on));
        }
        for (int i : floors.get(on).points) {
            Point p = points.get(i);
            if (distance(p.at, at) <= YIELD) {
                p.mobs = true;
                p.empty = 0;
                p.restUntil = 0;
            }
        }
    }

    /** The distance to a point with height counted thrice: the floor above is not next to what stands below it. */
    private double levelled(int i, double[] at) {
        double[] p = points.get(i).at;
        return distance(new double[] {p[0], p[1] * 3, p[2]}, new double[] {at[0], at[1] * 3, at[2]});
    }

    /** The player is here now. */
    public void playerAt(double x, double y, double z, long now) {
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

    /**
     * A fight is over, somewhere off the way to the point that was next. The round goes on the way round that is ahead
     * of the player, instead of turning back for that point; what is passed over comes at the end of the lap.
     *
     * @param yaw where the player is heading, degrees as Minecraft counts them
     */
    public void resume(double x, double z, double yaw, long now) {
        if (floor < 0 || floors.get(floor).loop.size() < 3) {
            return;
        }
        Floor f = floors.get(floor);
        int from = lastOn(f);
        int on = unvisited(f, from, 1, now);
        int back = unvisited(f, from, -1, now);
        if (on < 0) {
            return;
        }
        if (cost(on, x, z, yaw) <= cost(back, x, z, yaw)) {
            current = on;
        } else {
            Collections.reverse(f.loop);
            current = back;
        }
    }

    private double cost(int i, double x, double z, double yaw) {
        double dx = points.get(i).at[0] - x, dz = points.get(i).at[2] - z;
        double turn = Math.abs(Math.IEEEremainder(Math.toDegrees(Math.atan2(-dx, dz)) - yaw, 360));
        return MobChoice.cost(Math.hypot(dx, dz), turn);
    }

    /** There is no way to point {@code i} now. */
    public void failed(int i, long now) {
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
    public int next(long now) {
        if (current >= 0) {
            return current;
        }
        if (points.isEmpty()) {
            return -1;
        }
        if (floor < 0) {
            enter(floorOf[lastVisited()], lastVisited(), now);
        }
        Floor f = floors.get(floor);
        List<Integer> worth = worth(f, now);
        while (worth.isEmpty() && grow(f)) {
            worth = worth(f, now);
        }
        fit(f, worth);
        current = onward(f, now);
        if (current < 0) { // a lap is done
            boolean tooSoon = f.loop.stream().anyMatch(i -> now - points.get(i).lastVisit < RESPAWN_MS);
            lapStart = now;
            // Back before the mobs are: take in more ground here first, as long as here is where mobs are. Until there is
            // some: the same few points again would be to and fro between them.
            while (current < 0 && tooSoon && (mobsThisLap || f.reach < 2 * EXPLORE) && grow(f)) {
                fit(f, worth(f, now));
                current = onward(f, now);
            }
            if (current < 0) {
                int to = bestFloor(now);
                if (to < 0) {
                    return -1;
                }
                if (to != floor) {
                    enter(to, nearestOf(floors.get(to), lastVisited()), now);
                    f = floors.get(to);
                }
            }
            mobsThisLap = false;
            if (current < 0) {
                fit(f, worth(f, now));
                current = onward(f, now);
            }
            if (current < 0) { // all of it was left just now
                current = longestLeft(now);
                if (current >= 0 && floorOf[current] != floor) {
                    enter(floorOf[current], current, now);
                }
            }
        }
        return current;
    }

    /** The point, on any floor, most worth the way for the time since it was left; -1 without one. */
    private int longestLeft(long now) {
        int here = lastVisited();
        int best = -1;
        double most = 0;
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            double since = Math.min(1, (now - p.lastVisit) / (double) RESPAWN_MS);
            double score = p.restUntil > now || i == here ? 0 : p.worth() * since * since / (VISIT + way(here, i));
            if (score > most) {
                best = i;
                most = score;
            }
        }
        return best;
    }

    private void enter(int to, int at, long now) {
        floor = to;
        lapStart = now;
        mobsThisLap = false;
        if (floors.get(to).entry < 0) {
            floors.get(to).entry = at;
        }
    }

    /**
     * The next point of this lap: on from the last one visited, without those a fight led past just now. -1 at the end
     * of the lap, or halfway through one that has shown no mob.
     */
    private int onward(Floor f, long now) {
        int from = lastOn(f);
        long done = f.loop.stream().filter(i -> points.get(i).lastVisit >= lapStart).count();
        if (!mobsThisLap && done * 2 > f.loop.size() && f.reach >= 2 * EXPLORE) {
            return -1;
        }
        return unvisited(f, from, 1, now);
    }

    /** The first point of the round not visited this lap, going {@code step} (1 or -1) from index {@code from}; or -1. */
    private int unvisited(Floor f, int from, int step, long now) {
        for (int k = 1; k <= f.loop.size(); k++) {
            int i = f.loop.get(Math.floorMod(from + k * step, f.loop.size()));
            long visit = points.get(i).lastVisit;
            if (visit < lapStart && now - visit > JUST_LEFT_MS) {
                return i;
            }
        }
        return -1;
    }

    /** Takes in more of a floor; false when the round has all of it. */
    private boolean grow(Floor f) {
        if (f.entry < 0 || f.points.stream().noneMatch(i -> way(f.entry, i) > f.reach && way(f.entry, i) < Double.POSITIVE_INFINITY)) {
            return false;
        }
        f.reach += EXPLORE / 2;
        return true;
    }

    /** The floor where the most mobs should be back for the way there and round it; -1 when all of them rest. */
    private int bestFloor(long now) {
        int here = lastVisited();
        int best = -1;
        double most = 0;
        for (int i = 0; i < floors.size(); i++) {
            Floor f = floors.get(i);
            int in = nearestOf(f, here);
            if (f.entry < 0) {
                f.entry = in;
            }
            List<Integer> worth = worth(f, now);
            if (worth.isEmpty()) {
                continue;
            }
            List<Integer> loop;
            if (f.points.stream().allMatch(p -> points.get(p).lastVisit < 0)) {
                loop = round(f.points); // not seen yet: all of it, or it would only count the bit around its stairs
            } else {
                fit(f, worth);
                loop = f.loop;
            }
            double back = 0;
            for (int p : loop) {
                Point at = points.get(p);
                // Squared: half the time gone is not half a mob, most are only back near the end of it.
                double since = Math.min(1, (now - at.lastVisit) / (double) RESPAWN_MS);
                back += at.worth() * since * since;
            }
            double score = back / (1 + (i == floor ? 0 : way(here, in)) + length(loop));
            if (best < 0 || score > most) {
                best = i;
                most = score;
            }
        }
        return best;
    }

    private int nearestOf(Floor f, int from) {
        int best = f.points.get(0);
        for (int i : f.points) {
            if (cost[from][i] < cost[from][best]) {
                best = i;
            }
        }
        return best;
    }

    /** The point the player was at last; the start when none yet. */
    private int lastVisited() {
        int from = 0;
        for (int i = 1; i < points.size(); i++) {
            if (points.get(i).lastVisit > points.get(from).lastVisit) {
                from = i;
            }
        }
        return from;
    }

    /** Where on a floor's round the player was last, as an index of the round. */
    private int lastOn(Floor f) {
        int from = 0;
        for (int i = 1; i < f.loop.size(); i++) {
            if (points.get(f.loop.get(i)).lastVisit > points.get(f.loop.get(from)).lastVisit) {
                from = i;
            }
        }
        return from;
    }

    /** The points of a floor to go round: near its entry or a mob, and not resting. */
    private List<Integer> worth(Floor f, long now) {
        List<Integer> out = new ArrayList<>();
        int number = floors.indexOf(f);
        for (int i : f.points) {
            Point p = points.get(i);
            if (p.restUntil <= now && (way(f.entry, i) <= f.reach
                    || mobs.stream().anyMatch(m -> m.floor == number && distance(m.at, p.at) <= EXPLORE))) {
                out.add(i);
            }
        }
        return out;
    }

    /**
     * Brings the round to these points, each new one where it adds the least way. The rest keeps its order: laid out
     * anew at every change, a round never gets to its far side.
     */
    private void fit(Floor f, List<Integer> worth) {
        List<Integer> loop = f.loop;
        loop.retainAll(worth);
        if (loop.size() < 3) {
            f.loop = worth.isEmpty() ? new ArrayList<>() : round(worth);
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

    /** Length of the current floor's round (blocks walked). */
    double length() {
        return length(loop());
    }

    private double length(List<Integer> loop) {
        double sum = 0;
        for (int i = 0; i < loop.size(); i++) {
            sum += way(loop.get(i), loop.get((i + 1) % loop.size()));
        }
        return sum;
    }

    /** The points of the current floor's round, in walking order. */
    public List<Integer> loop() {
        return floor < 0 ? List.of() : floors.get(floor).loop;
    }

    /** Floors found, and the one being walked (1 = the first). */
    int floors() {
        return floors.size();
    }

    int floor() {
        return floor + 1;
    }

    public double[] at(int i) {
        return points.get(i).at;
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
