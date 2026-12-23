package io.github.bogdanvelicu.kelpie.util.path;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;

/**
 * The old "AOTV: Direct" travel mode, kept to compare {@link TravelPlanner} with ({@code TravelCompareTest}).
 *
 * <p>Direct teleport travel: close the distance to the destination with Instant Transmission clicks, the way a player
 * spams the Aspect of the Void toward where they are going, instead of walking a ground route and teleporting along
 * it.
 *
 * <p><b>The line.</b> {@link OpenAir#route} finds the way through open air in 3D, straight wherever nothing is in the way:
 * any block the body fits in counts (floor or not), moves go in all 26 directions, and blocks hugging a wall cost more,
 * so the line keeps to the middle of tunnels and away from ledges, where clicks have room. It is no walking route: it
 * crosses caverns in mid-air and climbs shafts.
 *
 * <p><b>The clicks.</b> {@link #choose} picks each click from where the player really is: aims at points of the line
 * up to about two ranges ahead (farthest first), with small offsets, each landing worked out with
 * {@link Transmission}; the click that lands on the line farthest along it wins. The line only says which way to go,
 * so a click that lands a block off does not matter: the next is aimed from there. When the end is near, mana runs
 * out or no click gets on, the walker plans the last stretch on foot: a short search.
 */
public final class Approach {
    /** A click: look this way; the model lands it at {@code landing}, {@code gain} blocks further along the line. */
    public record Choice(float yaw, float pitch, int[] landing, int at, double gain) {
    }

    /** A click must move the player at least this far along the line (blocks) to be worth its mana. */
    public static final double MIN_GAIN = 4.0;
    /** Points of the line searched ahead of the player's, for aim points and for landings. */
    static final int AHEAD = 48;
    /** A landing is on the line when within this distance of a point of it (height counting double). */
    static final double ON_LINE = 4.0;
    /** Offsets (degrees) tried around each aim point. */
    static final float[] YAW_OFFSETS = {0f, -6f, 6f, -12f, 12f};
    static final float[] PITCH_OFFSETS = {0f, -5f, 5f};
    /** Heights above an aim point's feet the aim passes at: a bump at foot height ahead is cleared by aiming higher. */
    static final double[] AIM_HEIGHTS = {0, 1, 2};
    /** Feet height gained by a jump: a click blocked from the ground is tried from there. */
    public static final double JUMP_HEIGHT = 1.2;

    private Approach() {
    }

    /** A walk along the line climbs at most this many blocks above where it starts; past that, a new line. */
    static final int MAX_WALK_RISE = 5;

    /**
     * A ground route as a line for clicking: its nodes a block up where there is headroom (clicks land in the air
     * anyway), string-pulled through open air ({@link OpenAir#smooth}).
     */
    static List<int[]> straightened(BlockSnapshot.Lookup w, List<PathNode> nodes) {
        if (nodes.size() < 2) {
            return null;
        }
        List<int[]> pts = new ArrayList<>();
        for (PathNode n : nodes) {
            boolean up = (BlockClass.of(w.at(n.x(), n.y() + 2, n.z())) & BlockClass.PASSABLE) != 0;
            pts.add(new int[] {n.x(), up ? n.y() + 1 : n.y(), n.z()});
        }
        return OpenAir.smooth(w, pts, pts.getFirst(), pts.getLast());
    }

    // ------------------------------------------------------------------ the clicks

    private static double sq(double v) {
        return v * v;
    }

    /** The line's point nearest feet (x, y, z) among {@code from - 2} .. {@code from + AHEAD} (height counts double). */
    public static int nearest(List<int[]> line, int from, double x, double y, double z) {
        int best = Math.max(0, from - 2);
        double bestD = Double.MAX_VALUE;
        for (int i = Math.max(0, from - 2); i < Math.min(line.size(), from + AHEAD); i++) {
            int[] n = line.get(i);
            double d = sq(n[0] + 0.5 - x) + sq((n[1] - y) * 2) + sq(n[2] + 0.5 - z);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /**
     * The best click from feet position (x, y, z), the player being at point {@code at} of the line, or null when no
     * click lands {@link #MIN_GAIN} further along it. Clicks {@code allowed} rejects (refused from here before) are
     * skipped; among near-equal gains the one needing least turn from the camera ({@code yaw}, {@code pitch}) wins.
     */
    public static Choice choose(Transmission.Free g, List<int[]> line, double[] arc, int at, double x, double y,
                                double z, float yaw, float pitch, double range, BiPredicate<Float, Float> allowed) {
        Choice best = null;
        double bestScore = -Double.MAX_VALUE;
        int last = Math.min(line.size() - 1, at + AHEAD);
        for (int j = last; j > at; j -= (j - at > 12 ? 2 : 1)) {
            int[] n = line.get(j);
            double tx = n[0] + 0.5 - x, tz = n[2] + 0.5 - z;
            double flat = Math.hypot(tx, tz);
            double dist = Math.hypot(flat, n[1] - y);
            if (dist < 2 || dist > range * 2) {
                continue;
            }
            if (best != null && arc[j] - arc[at] < best.gain() - 1) {
                break; // nothing nearer can beat what a farther aim already reached
            }
            float baseYaw = (float) Math.toDegrees(Math.atan2(-tx, tz));
            for (int v = 0; v < AIM_HEIGHTS.length * YAW_OFFSETS.length * PITCH_OFFSETS.length; v++) {
                double ty = n[1] + AIM_HEIGHTS[v % AIM_HEIGHTS.length] - y; // the line's origin is as high above the feet
                float dyaw = YAW_OFFSETS[v / AIM_HEIGHTS.length % YAW_OFFSETS.length];
                float dpitch = PITCH_OFFSETS[v / (AIM_HEIGHTS.length * YAW_OFFSETS.length)];
                {
                    float aimYaw = baseYaw + dyaw;
                    float aimPitch = Math.clamp((float) -Math.toDegrees(Math.atan2(ty, flat)) + dpitch, -89f, 89f);
                    if (!allowed.test(aimYaw, aimPitch)) {
                        continue;
                    }
                    Choice c = evaluate(g, line, arc, at, x, y, z, aimYaw, aimPitch, range);
                    if (c == null) {
                        continue;
                    }
                    double turn = Math.abs(Glide.wrap(aimYaw - yaw)) + Math.abs(aimPitch - pitch);
                    double score = c.gain() - turn * 0.02;
                    if (score > bestScore) {
                        bestScore = score;
                        best = c;
                    }
                }
            }
        }
        return best;
    }

    /**
     * The click at exactly ({@code aimYaw}, {@code aimPitch}) from feet position (x, y, z), the player being at point
     * {@code at} of the line: where it lands and how far along the line that is, or null when it is blocked at once,
     * passes too close to blocks, lands off the line or gains less than {@link #MIN_GAIN}.
     */
    public static Choice evaluate(Transmission.Free g, List<int[]> line, double[] arc, int at, double x, double y,
                                  double z, float aimYaw, float aimPitch, double range) {
        int sx = (int) Math.floor(x), sy = (int) Math.floor(y + Transmission.ORIGIN), sz = (int) Math.floor(z);
        double[] d = Transmission.dir(aimYaw, aimPitch);
        int[] l = Transmission.hop(g, x, y, z, d, range);
        if (l[0] == sx && l[1] == sy && l[2] == sz) {
            return null; // blocked at once
        }
        if (!Transmission.roomy(g, x, y, z, d, Transmission.travel(x, y, z, l) - 0.5, Transmission.MARGIN)) {
            return null; // too close to blocks along the way: Hypixel may refuse it
        }
        int k = onLine(line, at, l);
        if (k < 0) {
            return null;
        }
        double gain = arc[k] - arc[at];
        return gain < MIN_GAIN ? null : new Choice(aimYaw, aimPitch, l, k, gain);
    }

    /**
     * The point of the line landing {@code l} puts the player at: the nearest one (as the walker will place them, so a
     * click counts for exactly the progress it makes), or -1 when even that is more than {@link #ON_LINE} away.
     */
    static int onLine(List<int[]> line, int at, int[] l) {
        int k = nearest(line, at, l[0] + 0.5, l[1], l[2] + 0.5);
        int[] n = line.get(k);
        return sq(n[0] - l[0]) + sq((n[1] - l[1]) * 2) + sq(n[2] - l[2]) <= ON_LINE * ON_LINE ? k : -1;
    }

    /** Farthest a stall is walked along the line before clicking again (blocks of line). */
    public static final int WALK_AHEAD = 16;

    /**
     * Where to walk when no click gets on: the floor under the farthest point of the line within {@link #WALK_AHEAD}
     * blocks of it past {@code at} that has one at most 3 blocks down, as {x, y, z (feet), line point}, or null. From
     * there (or on the way) clicks are tried again.
     */
    public static int[] walkTarget(Transmission.Free g, List<int[]> line, double[] arc, int at) {
        int[] best = null;
        int[] a = line.get(at);
        int base = FlightPilot.groundBelow(g, a[0], a[1], a[2]);
        if (base == Integer.MIN_VALUE) {
            base = a[1];
        }
        for (int k = at + 1; k < line.size() && arc[k] - arc[at] <= WALK_AHEAD; k++) {
            int[] n = line.get(k);
            int floor = FlightPilot.groundBelow(g, n[0], n[1], n[2]);
            if (floor != Integer.MIN_VALUE && n[1] - floor <= 3 && floor - base <= MAX_WALK_RISE) {
                best = new int[] {n[0], floor, n[2], k};
            }
        }
        return best;
    }

    /**
     * Simulates clicking along the line from its start until no click gets on or fewer than {@code close} blocks of
     * it are left: the feet points after each click. For tests; the walker clicks one at a time from the real position.
     */
    public static List<double[]> simulate(Transmission.Free g, List<int[]> line, double range, double close,
                                          int maxClicks) {
        return simulate(g, line, range, close, maxClicks, new double[1], false);
    }

    /** As above; {@code walked[0]} gets the blocks of line walked where no click got on; {@code falls}: between clicks. */
    public static List<double[]> simulate(Transmission.Free g, List<int[]> line, double range, double close,
                                          int maxClicks, double[] walked, boolean falls) {
        double[] arc = OpenAir.arc(line);
        List<double[]> out = new ArrayList<>();
        double x = line.get(0)[0] + 0.5, y = line.get(0)[1], z = line.get(0)[2] + 0.5;
        float yaw = 0, pitch = 0;
        int at = 0;
        for (int i = 0; i < maxClicks && arc[arc.length - 1] - arc[at] > close; i++) {
            Choice c = choose(g, line, arc, at, x, y, z, yaw, pitch, range, (a, b) -> true);
            if (falls && c != null && !out.isEmpty()) {
                // It falls while the camera turns, and clicks from there: as in every other trial.
                double fell = y - TravelClock.fallen(g, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z),
                        TravelClock.angle(Transmission.dir(yaw, pitch), Transmission.dir(c.yaw(), c.pitch())), 0);
                Choice from = choose(g, line, arc, at, x, fell, z, c.yaw(), c.pitch(), range, (a, b) -> true);
                if (from != null) {
                    y = fell;
                    c = from;
                }
            }
            if (c == null) {
                c = choose(g, line, arc, at, x, y + JUMP_HEIGHT, z, yaw, pitch, range, (a, b) -> true);
            }
            if (c == null && g.free((int) Math.floor(x), (int) Math.floor(y) - 1, (int) Math.floor(z))) {
                // Nothing from up here: fall to the floor (as the player would) and look again from there.
                int floor = FlightPilot.groundBelow(g, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
                if (floor != Integer.MIN_VALUE) {
                    y = floor;
                    at = nearest(line, at, x, y, z);
                    i--;
                    continue;
                }
            }
            if (c == null) {
                int[] t = walkTarget(g, line, arc, at);
                if (t == null) {
                    break;
                }
                walked[0] += arc[t[3]] - arc[at];
                at = t[3];
                x = t[0] + 0.5;
                y = t[1];
                z = t[2] + 0.5;
                continue;
            }
            yaw = c.yaw();
            pitch = c.pitch();
            x = c.landing()[0] + 0.5;
            y = c.landing()[1];
            z = c.landing()[2] + 0.5;
            at = nearest(line, at, x, y, z); // where the player really is, not where the click was matched
            out.add(new double[] {x, y, z, arc[arc.length - 1] - arc[at]});
        }
        return out;
    }
}
