package io.github.bogdanvelicu.kelpie.util.path;

import java.util.List;

/**
 * The old "AOTV: Aerial" travel mode's clicks, kept to compare {@link TravelPlanner} with. Steered teleport travel, the way players use Instant Transmission: click every few ticks, each time aimed from
 * where the last click really put you at the farthest point of the route about one range ahead, nudging the camera
 * between clicks. Each click re-aims from the true position, so the {@link Transmission} model only has to be right
 * about the next hop (and a block off in height does not matter); the planned route only says which way to go.
 *
 * <p>{@link #choose} is pure: the walker ({@link PathExecutor}) asks it every tick for the click to make next.
 */
public final class Glide {
    /** A click: look this way; the model lands it near route node {@code node}, {@code gain} blocks further along. */
    public record Choice(float yaw, float pitch, int node, double gain, int[] landing) {
    }

    /** A click must move the player at least this far along the route (blocks) to be worth its mana. */
    public static final double MIN_GAIN = 4.0;
    /** Route nodes searched ahead of the current one, for aim points and for landings. */
    static final int AHEAD = 60;
    /** A landing matches a route node within this distance across (blocks)... */
    static final double MATCH_XZ = 2.5;
    /** ...and from this far below it to this far above it (a hop lands in the air; the next click comes soon). */
    static final int MATCH_BELOW = 1;
    static final int MATCH_ABOVE = 4;
    /** Falling from a landing may not end more than this far below the route node it matched (blocks). */
    static final int SAFE_DROP = 3;
    /** Heights above the route node's feet the aim is tried at (0.5: level with where the hop starts). */
    static final double[] AIM_HEIGHTS = {0.5, 1.5, 2.5};
    /** Yaw offsets (degrees) tried around each aim point: a wall or a corner can make a slightly different line work. */
    static final float[] YAW_OFFSETS = {0f, -8f, 8f, -16f, 16f};

    private Glide() {
    }

    /**
     * The route with a point about every block: a planned flight is one step from launch to landing (up to ~32 blocks),
     * and a click landing in between must still count as progress. {@code orig[i]} is the planned node point
     * {@code i} leads to.
     */
    public record Route(List<PathNode> nodes, int[] orig) {
    }

    public static Route densify(List<PathNode> path) {
        List<PathNode> out = new java.util.ArrayList<>();
        java.util.List<Integer> orig = new java.util.ArrayList<>();
        out.add(path.get(0));
        orig.add(0);
        for (int i = 1; i < path.size(); i++) {
            PathNode a = path.get(i - 1);
            PathNode b = path.get(i);
            double d = a.center().distanceTo(b.center());
            int steps = (int) Math.floor(d);
            // A flight goes over at the higher end's height and drops at the landing: points straight between a launch
            // and a landing far below would run through rock and pull progress backwards.
            boolean flight = b.move() == PathNode.Move.FLIGHT;
            for (int s = 1; s < steps; s++) {
                double f = (double) s / steps;
                PathNode m = new PathNode((int) Math.floor(a.x() + 0.5 + (b.x() - a.x()) * f),
                        flight ? Math.max(a.y(), b.y()) : (int) Math.round(a.y() + (b.y() - a.y()) * f),
                        (int) Math.floor(a.z() + 0.5 + (b.z() - a.z()) * f), PathNode.Move.WALK);
                PathNode last = out.get(out.size() - 1);
                if (m.x() != last.x() || m.y() != last.y() || m.z() != last.z()) {
                    out.add(m);
                    orig.add(i);
                }
            }
            out.add(b);
            orig.add(i);
        }
        return new Route(out, orig.stream().mapToInt(Integer::intValue).toArray());
    }

    /** Cumulative distance along the route at each node (blocks). */
    public static double[] arc(List<PathNode> path) {
        double[] a = new double[path.size()];
        for (int i = 1; i < path.size(); i++) {
            a[i] = a[i - 1] + path.get(i - 1).center().distanceTo(path.get(i).center());
        }
        return a;
    }

    /** The route node nearest to (x, y, z) among {@code from - 1} .. {@code from + AHEAD}. */
    public static int nearest(List<PathNode> path, int from, double x, double y, double z) {
        int best = Math.max(0, from - 1);
        double bestD = Double.MAX_VALUE;
        for (int i = Math.max(0, from - 1); i < Math.min(path.size(), from + AHEAD); i++) {
            PathNode n = path.get(i);
            double dx = n.x() + 0.5 - x;
            double dy = (n.y() - y) * 2; // height counts double: a floor below is a different place
            double dz = n.z() + 0.5 - z;
            double d = dx * dx + dy * dy + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /**
     * The best click from feet position (x, y, z), {@code at} being the route node the player is at, or null when
     * no aim lands at least {@link #MIN_GAIN} further along the route. Among equal gains the one nearest the current
     * camera ({@code yaw}, {@code pitch}) wins, so the aim drifts like a player's instead of jumping.
     */
    public static Choice choose(Transmission.Free g, List<PathNode> path, double[] arc, int at, double x, double y,
                                double z, float yaw, float pitch, double range) {
        return choose(g, path, arc, at, x, y, z, yaw, pitch, range, (a, b) -> true);
    }

    /** Aims more than this far (degrees) off the way the route goes from here are never taken: no teleporting back. */
    static final float MAX_OFF_ROUTE = 100f;

    /** As {@link #choose}, skipping aims {@code allowed} rejects (clicks Hypixel refused from here before). */
    public static Choice choose(Transmission.Free g, List<PathNode> path, double[] arc, int at, double x, double y,
                                double z, float yaw, float pitch, double range,
                                java.util.function.BiPredicate<Float, Float> allowed) {
        Choice best = null;
        double bestScore = -Double.MAX_VALUE;
        float heading = Float.NaN;
        for (int k = at + 1; k < path.size(); k++) {
            PathNode n = path.get(k);
            double hx = n.x() + 0.5 - x;
            double hz = n.z() + 0.5 - z;
            if (arc[k] - arc[at] >= 6 && hx * hx + hz * hz >= 4) {
                heading = (float) Math.toDegrees(Math.atan2(-hx, hz));
                break;
            }
        }
        int startX = (int) Math.floor(x);
        int startY = (int) Math.floor(y + 0.5);
        int startZ = (int) Math.floor(z);
        for (int j = path.size() - 1; j > at; j--) {
            if (j > at + AHEAD) {
                continue;
            }
            PathNode n = path.get(j);
            double tx = n.x() + 0.5 - x;
            double tz = n.z() + 0.5 - z;
            double flat = Math.sqrt(tx * tx + tz * tz);
            if (flat < 2 || flat > range * 2) {
                continue; // too close to need a click; too far for an aim point to mean anything
            }
            for (int v = 0; v < AIM_HEIGHTS.length * YAW_OFFSETS.length; v++) {
                double ty = n.y() + AIM_HEIGHTS[v % AIM_HEIGHTS.length] - (y + 0.5);
                float aimYaw = (float) Math.toDegrees(Math.atan2(-tx, tz)) + YAW_OFFSETS[v / AIM_HEIGHTS.length];
                float aimPitch = (float) -Math.toDegrees(Math.atan2(ty, flat));
                if (aimPitch < -60 || aimPitch > 60) {
                    continue;
                }
                if (!Float.isNaN(heading) && Math.abs(wrap(aimYaw - heading)) > MAX_OFF_ROUTE) {
                    continue;
                }
                if (!allowed.test(aimYaw, aimPitch)) {
                    continue;
                }
                double[] d = Transmission.dir(aimYaw, aimPitch);
                int[] l = Transmission.hop(g, x, y, z, d, range);
                if (l[0] == startX && l[1] == startY && l[2] == startZ) {
                    continue; // blocked at once
                }
                if (!Transmission.roomy(g, x, y, z, d, Transmission.travel(x, y, z, l) - 0.5, Transmission.MARGIN)) {
                    continue; // too close to blocks along the way
                }
                int k = match(g, path, at, l);
                if (k < 0) {
                    continue;
                }
                double gain = arc[k] - arc[at];
                if (gain < MIN_GAIN) {
                    continue;
                }
                double turn = Math.abs(wrap(aimYaw - yaw)) + Math.abs(aimPitch - pitch);
                double score = gain - turn * 0.02; // a degree of turn is worth 2 cm of progress
                if (score > bestScore) {
                    bestScore = score;
                    best = new Choice(aimYaw, aimPitch, k, gain, l);
                }
            }
        }
        return best;
    }

    /**
     * The farthest route node after {@code at} that landing block {@code l} counts as reaching, or -1: near it across,
     * within its height band, and a fall from there ending not far below it.
     */
    static int match(Transmission.Free g, List<PathNode> path, int at, int[] l) {
        int ground = groundBelow(g, l[0], l[1], l[2]);
        for (int k = Math.min(path.size() - 1, at + AHEAD); k > at; k--) {
            PathNode n = path.get(k);
            double dx = n.x() + 0.5 - (l[0] + 0.5);
            double dz = n.z() + 0.5 - (l[2] + 0.5);
            int dy = l[1] - n.y();
            if (dx * dx + dz * dz <= MATCH_XZ * MATCH_XZ && dy >= -MATCH_BELOW && dy <= MATCH_ABOVE
                    && ground >= n.y() - SAFE_DROP) {
                return k;
            }
        }
        return -1;
    }

    /** The feet height a fall from (x, y, z) ends at, searching 40 blocks down (Integer.MIN_VALUE: no floor). */
    static int groundBelow(Transmission.Free g, int x, int y, int z) {
        for (int fy = y; fy > y - 40; fy--) {
            if (!g.free(x, fy - 1, z)) {
                return fy;
            }
        }
        return Integer.MIN_VALUE;
    }

    static float wrap(float deg) {
        deg %= 360f;
        if (deg >= 180f) {
            deg -= 360f;
        }
        if (deg < -180f) {
            deg += 360f;
        }
        return deg;
    }
}
