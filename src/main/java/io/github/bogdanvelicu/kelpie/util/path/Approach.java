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
 * Direct teleport travel: close the distance to the destination with Instant Transmission clicks, the way a player
 * spams the Aspect of the Void toward where they are going, instead of walking a ground route and teleporting along
 * it.
 *
 * <p><b>The line.</b> {@link #route} finds the way through open air in 3D, straight wherever nothing is in the way:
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
    /** Extra cost per block next to a wall, floor or ceiling: the line keeps to open air. */
    static final float WALL_COST = 4f;
    /** Extra cost per block with a block at a diagonal (open on the four sides): a little room to aim through. */
    static final float CORNER_COST = 1f;
    /** Search box margin around the start and end (blocks across / up and down). */
    static final int MARGIN_XZ = 48;
    static final int MARGIN_Y = 48;
    /** Gives up after this many blocks explored. */
    static final int MAX_NODES = 300_000;
    /** ...or after this long: the walker clicks along the part found and looks again from there. */
    static final long MAX_NANOS = 1_500_000_000L;
    /** Weight on the straight-line estimate: a little greedy, for speed. */
    static final float HEURISTIC_WEIGHT = 2.0f;

    private Approach() {
    }

    /** Block states by position (a {@link BlockSnapshot}, a test world). */
    @FunctionalInterface
    public interface Blocks {
        net.minecraft.world.level.block.state.BlockState at(int x, int y, int z);
    }

    // ------------------------------------------------------------------ the line

    private static boolean body(Blocks w, int x, int y, int z) {
        return cell(w, x, y, z) && cell(w, x, y + 1, z);
    }

    /** Whether a body at (x, y, z) has open blocks on all four sides at both heights: room for a click's line. */
    private static boolean roomy(Blocks w, int x, int y, int z) {
        for (int dy = 0; dy <= 1; dy++) {
            if (!cell(w, x + 1, y + dy, z) || !cell(w, x - 1, y + dy, z) || !cell(w, x, y + dy, z + 1)
                    || !cell(w, x, y + dy, z - 1)) {
                return false;
            }
        }
        return true;
    }

    /** Within this many blocks of its ends the line may squeeze through (out of a vein's pocket, into the goal's). */
    static final int SQUEEZE = 6;
    /** Extra cost per block of tight space (not {@link #roomy}): taken only where open space does not go through. */
    static final float TIGHT_COST = 8f;
    /** A walk along the line climbs at most this many blocks above where it starts; past that, a new line. */
    static final int MAX_WALK_RISE = 5;

    private static boolean cell(Blocks w, int x, int y, int z) {
        int c = BlockClass.of(w.at(x, y, z));
        return (c & BlockClass.PASSABLE) != 0 && (c & (BlockClass.LAVA | BlockClass.DANGER)) == 0;
    }

    /**
     * Extra cost of a body at (x, y, z) for how close blocks are: {@link #WALL_COST} with one right beside it (at either
     * height) or above the head, {@link #CORNER_COST} with one only at a diagonal, else nothing. A floor right below
     * is fine (the line may run along the ground).
     */
    private static float closeness(Blocks w, int x, int y, int z) {
        for (int dy = 0; dy <= 1; dy++) {
            if (!cell(w, x + 1, y + dy, z) || !cell(w, x - 1, y + dy, z) || !cell(w, x, y + dy, z + 1)
                    || !cell(w, x, y + dy, z - 1)) {
                return WALL_COST;
            }
        }
        if (!cell(w, x, y + 2, z)) {
            return WALL_COST;
        }
        for (int dy = 0; dy <= 1; dy++) {
            if (!cell(w, x + 1, y + dy, z + 1) || !cell(w, x - 1, y + dy, z - 1) || !cell(w, x - 1, y + dy, z + 1)
                    || !cell(w, x + 1, y + dy, z - 1)) {
                return CORNER_COST;
            }
        }
        return 0;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    private static int kx(long k) {
        return (int) (k >> 38) << 6 >> 6;
    }

    private static int ky(long k) {
        return (int) (k & 0xFFF) << 20 >> 20;
    }

    private static int kz(long k) {
        return (int) ((k >> 12) & 0x3FFFFFF) << 6 >> 6;
    }

    /**
     * The line through open air from feet block {@code from} to feet block {@code to} (both included), or null when
     * none is found within the box around them; {@code cancelled} is polled. Runs off the client thread on a
     * snapshot.
     */
    public static List<int[]> route(Blocks w, int[] from, int[] to, BooleanSupplier cancelled) {
        int[] bx = box(from, to);
        int minX = bx[0], minY = bx[1], minZ = bx[2], maxX = bx[3], maxY = bx[4], maxZ = bx[5];
        long start = key(from[0], from[1], from[2]);
        long goal = key(to[0], to[1], to[2]);
        Long2FloatOpenHashMap g = new Long2FloatOpenHashMap();
        g.defaultReturnValue(Float.MAX_VALUE);
        Long2LongOpenHashMap parent = new Long2LongOpenHashMap();
        LongOpenHashSet closed = new LongOpenHashSet();
        PriorityQueue<long[]> open = new PriorityQueue<>((a, b) -> Float.compare(Float.intBitsToFloat((int) a[1]),
                Float.intBitsToFloat((int) b[1])));
        g.put(start, 0f);
        open.add(new long[] {start, Float.floatToIntBits(h(from[0], from[1], from[2], to))});
        long best = start;
        float bestH = Float.MAX_VALUE;
        long deadline = System.nanoTime() + MAX_NANOS;
        while (!open.isEmpty()) {
            long cur = open.poll()[0];
            if (!closed.add(cur)) {
                continue;
            }
            if (cur == goal) {
                lastExplored = closed.size();
                return smooth(w, trace(parent, start, goal), from, to);
            }
            if (closed.size() > MAX_NODES || (closed.size() & 4095) == 0
                    && (cancelled.getAsBoolean() || System.nanoTime() > deadline)) {
                break;
            }
            int x = kx(cur), y = ky(cur), z = kz(cur);
            float hc = h(x, y, z, to);
            if (hc < bestH) {
                bestH = hc;
                best = cur;
            }
            float gc = g.get(cur);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        int nx = x + dx, ny = y + dy, nz = z + dz;
                        if (nx < minX || nx > maxX || ny < minY || ny > maxY || nz < minZ || nz > maxZ) {
                            continue;
                        }
                        long nk = key(nx, ny, nz);
                        if (closed.contains(nk) || !body(w, nx, ny, nz)) {
                            continue;
                        }
                        // Away from its ends the line keeps to space a click fits through where there is any: a tight
                        // tunnel (the only way into some places) costs extra, and is walked.
                        boolean tight = !roomy(w, nx, ny, nz) && near(nx, ny, nz, from) > SQUEEZE
                                && near(nx, ny, nz, to) > SQUEEZE;
                        // No cutting corners: each axis step on its own must fit too.
                        if (dx != 0 && dy != 0 || dx != 0 && dz != 0 || dy != 0 && dz != 0) {
                            if (dx != 0 && !body(w, x + dx, y, z) || dy != 0 && !body(w, x, y + dy, z)
                                    || dz != 0 && !body(w, x, y, z + dz)) {
                                continue;
                            }
                        }
                        float step = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                        float ng = gc + step * (1 + closeness(w, nx, ny, nz) + (tight ? TIGHT_COST : 0));
                        if (ng < g.get(nk)) {
                            g.put(nk, ng);
                            parent.put(nk, cur);
                            open.add(new long[] {nk, Float.floatToIntBits(ng + HEURISTIC_WEIGHT * h(nx, ny, nz, to))});
                        }
                    }
                }
            }
        }
        lastExplored = closed.size();
        // No way all the way: the line to the closest point reached, if it gets anywhere.
        return best == start ? null : smooth(w, trace(parent, start, best), from, to);
    }

    /** Straight cuts the line may take at most (blocks): longer ones are checked in pieces anyway. */
    static final int MAX_CUT = 40;

    /**
     * Straightens the line: from each point, jumps to the farthest later point (up to {@link #MAX_CUT} ahead) that a
     * straight cut reaches through open space ({@link #roomy}, or any body room near the ends), and fills the cut
     * back in a point per block. The search's grid moves zigzag across caverns; the clicks follow straight lines.
     */
    static List<int[]> smooth(Blocks w, List<int[]> line, int[] from, int[] to) {
        List<int[]> out = new ArrayList<>();
        out.add(line.get(0));
        int i = 0;
        while (i < line.size() - 1) {
            int j = Math.min(line.size() - 1, i + MAX_CUT);
            while (j > i + 1 && !straight(w, line.get(i), line.get(j), from, to)) {
                j--;
            }
            int[] a = line.get(i), b = line.get(j);
            int steps = Math.max(1, (int) Math.ceil(Math.sqrt(sq(b[0] - a[0]) + sq(b[1] - a[1]) + sq(b[2] - a[2]))));
            for (int s = 1; s <= steps; s++) {
                double f = (double) s / steps;
                int[] p = {(int) Math.floor(a[0] + 0.5 + (b[0] - a[0]) * f), (int) Math.floor(a[1] + 0.5 + (b[1] - a[1]) * f),
                        (int) Math.floor(a[2] + 0.5 + (b[2] - a[2]) * f)};
                int[] q = out.get(out.size() - 1);
                if (p[0] != q[0] || p[1] != q[1] || p[2] != q[2]) {
                    out.add(p);
                }
            }
            i = j;
        }
        return out;
    }

    /** Whether a body can move straight from point a to point b of the line through open space. */
    private static boolean straight(Blocks w, int[] a, int[] b, int[] from, int[] to) {
        double len = Math.sqrt(sq(b[0] - a[0]) + sq(b[1] - a[1]) + sq(b[2] - a[2]));
        int n = (int) Math.ceil(len / 0.25);
        for (int s = 1; s < n; s++) {
            double f = (double) s / n;
            double px = a[0] + 0.5 + (b[0] - a[0]) * f, py = a[1] + (b[1] - a[1]) * f, pz = a[2] + 0.5 + (b[2] - a[2]) * f;
            int x = (int) Math.floor(px), y = (int) Math.floor(py), z = (int) Math.floor(pz);
            if (!body(w, x, y, z)) {
                return false;
            }
            if (!roomy(w, x, y, z) && near(x, y, z, from) > SQUEEZE && near(x, y, z, to) > SQUEEZE) {
                return false;
            }
        }
        return true;
    }

    /** The box a line from {@code from} to {@code to} is searched in: {minX, minY, minZ, maxX, maxY, maxZ}. */
    public static int[] box(int[] from, int[] to) {
        return new int[] {Math.min(from[0], to[0]) - MARGIN_XZ, Math.min(from[1], to[1]) - MARGIN_Y,
                Math.min(from[2], to[2]) - MARGIN_XZ, Math.max(from[0], to[0]) + MARGIN_XZ,
                Math.max(from[1], to[1]) + MARGIN_Y, Math.max(from[2], to[2]) + MARGIN_XZ};
    }

    /** Blocks explored by the last {@link #route} (for tests and the debug log). */
    public static volatile int lastExplored;

    private static int near(int x, int y, int z, int[] p) {
        return Math.max(Math.abs(x - p[0]), Math.max(Math.abs(y - p[1]), Math.abs(z - p[2])));
    }

    private static float h(int x, int y, int z, int[] to) {
        float dx = x - to[0], dy = y - to[1], dz = z - to[2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static List<int[]> trace(Long2LongOpenHashMap parent, long start, long end) {
        List<int[]> out = new ArrayList<>();
        for (long k = end; ; k = parent.get(k)) {
            out.add(new int[] {kx(k), ky(k), kz(k)});
            if (k == start) {
                break;
            }
        }
        java.util.Collections.reverse(out);
        return out;
    }

    /** Cumulative length along the line at each point (blocks). */
    public static double[] arc(List<int[]> line) {
        double[] a = new double[line.size()];
        for (int i = 1; i < line.size(); i++) {
            int[] p = line.get(i - 1), q = line.get(i);
            a[i] = a[i - 1] + Math.sqrt(sq(p[0] - q[0]) + sq(p[1] - q[1]) + sq(p[2] - q[2]));
        }
        return a;
    }

    private static double sq(double v) {
        return v * v;
    }

    // ------------------------------------------------------------------ the clicks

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
     * The click that ends a trip from feet position (x, y, z) on a ledge too high to walk or jump up to: one after
     * which the player falls onto the floor of {@code end} or a cell beside it, or else the first of two that do (a
     * ledge is often open to one side only). A click along the line does not do: it goes the full {@code range} and
     * so past an end that is nearer. Null when neither gets there. Its gain is 2 for a last click, 1 for a first.
     */
    public static Choice finish(Transmission.Free g, int[] end, double x, double y, double z, float yaw, float pitch,
                                double range, BiPredicate<Float, Float> allowed) {
        Choice best = null;
        double bestScore = Double.MAX_VALUE;
        for (float[] aim : endAims(end, x, y, z, range)) {
            Choice c = allowed.test(aim[0], aim[1]) ? last(g, end, x, y, z, aim[0], aim[1], range) : null;
            double score = c == null ? Double.MAX_VALUE : turn(c, yaw, pitch) * 0.01
                    + Math.hypot(c.landing()[0] - end[0], c.landing()[2] - end[2]);
            if (score < bestScore) {
                bestScore = score;
                best = c;
            }
        }
        if (best != null) {
            return best;
        }
        java.util.Map<Long, Boolean> tried = new java.util.HashMap<>();
        for (int aimYaw = -180; aimYaw < 180; aimYaw += 15) {
            for (int aimPitch = -88; aimPitch <= 60; aimPitch += 6) {
                double turn = Math.abs(Glide.wrap(aimYaw - yaw)) + Math.abs(aimPitch - pitch);
                if (turn >= bestScore || !allowed.test((float) aimYaw, (float) aimPitch)) {
                    continue;
                }
                Choice c = first(g, end, x, y, z, aimYaw, aimPitch, range, tried);
                if (c != null) {
                    bestScore = turn;
                    best = c;
                }
            }
        }
        return best;
    }

    /** The click at exactly this aim when it is one {@link #finish} would take, else null. */
    public static Choice finishes(Transmission.Free g, int[] end, double x, double y, double z, float aimYaw,
                                  float aimPitch, double range) {
        Choice c = last(g, end, x, y, z, aimYaw, aimPitch, range);
        return c != null ? c : first(g, end, x, y, z, aimYaw, aimPitch, range, new java.util.HashMap<>());
    }

    /** How far the player has fallen when the next click goes (a few ticks of turning). */
    private static final double FALLEN = 1;

    private static double turn(Choice c, float yaw, float pitch) {
        return Math.abs(Glide.wrap(c.yaw() - yaw)) + Math.abs(c.pitch() - pitch);
    }

    /** Aims worth trying for the last click: at the end from just above its floor, and over it at full range. */
    private static float[][] endAims(int[] end, double x, double y, double z, double range) {
        double tx = end[0] + 0.5 - x, tz = end[2] + 0.5 - z, flat = Math.hypot(tx, tz);
        float yaw = (float) Math.toDegrees(Math.atan2(-tx, tz));
        float over = (float) -Math.toDegrees(Math.acos(Math.min(1, flat / range)));
        float[][] out = new float[12][];
        for (int i = 0; i < 4; i++) {
            float pitch = i == 3 ? over : (float) -Math.toDegrees(Math.atan2(end[1] + 0.2 + i * 0.6 - y, flat));
            for (int k = 0; k < 3; k++) {
                out[i * 3 + k] = new float[] {yaw + (k == 0 ? 0 : k == 1 ? -6 : 6), Math.clamp(pitch, -89f, 89f)};
            }
        }
        return out;
    }

    private static Choice last(Transmission.Free g, int[] end, double x, double y, double z, float aimYaw,
                               float aimPitch, double range) {
        double[] d = Transmission.dir(aimYaw, aimPitch);
        int[] l = Transmission.hop(g, x, y, z, d, range);
        if (Math.abs(l[0] - end[0]) > 1 || Math.abs(l[2] - end[2]) > 1 || l[1] < end[1] - 1
                || Math.abs(groundBelow(g, l[0], l[1], l[2]) - end[1]) > 1) {
            return null; // not over the ledge, or falls past it
        }
        return clear(g, x, y, z, d, l) ? new Choice(aimYaw, aimPitch, l, -1, 2) : null;
    }

    private static Choice first(Transmission.Free g, int[] end, double x, double y, double z, float aimYaw,
                                float aimPitch, double range, java.util.Map<Long, Boolean> tried) {
        double[] d = Transmission.dir(aimYaw, aimPitch);
        int[] l = Transmission.hop(g, x, y, z, d, range);
        double nx = l[0] + 0.5, nz = l[2] + 0.5;
        double ny = g.free(l[0], l[1] - 1, l[2]) ? l[1] - FALLEN : l[1];
        if (Math.sqrt(sq(end[0] - l[0]) + sq(end[1] - l[1]) + sq(end[2] - l[2])) > range + 1) {
            return null;
        }
        boolean on = tried.computeIfAbsent(net.minecraft.core.BlockPos.asLong(l[0], l[1], l[2]), k -> {
            for (float[] aim : endAims(end, nx, ny, nz, range)) {
                if (last(g, end, nx, ny, nz, aim[0], aim[1], range) != null) {
                    return true;
                }
            }
            return false;
        });
        return on && clear(g, x, y, z, d, l) ? new Choice(aimYaw, aimPitch, l, -1, 1) : null;
    }

    private static boolean clear(Transmission.Free g, double x, double y, double z, double[] d, int[] l) {
        double travel = Transmission.travel(x, y, z, l);
        return travel >= 1.5 && Transmission.roomy(g, x, y, z, d, travel - 0.5, Transmission.MARGIN);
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

    /** The feet height a fall from (x, y, z) ends at (40 blocks down at most), or Integer.MIN_VALUE. */
    static int groundBelow(Transmission.Free g, int x, int y, int z) {
        for (int fy = y; fy > y - 40; fy--) {
            if (!g.free(x, fy - 1, z)) {
                return fy;
            }
        }
        return Integer.MIN_VALUE;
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
        int base = groundBelow(g, a[0], a[1], a[2]);
        if (base == Integer.MIN_VALUE) {
            base = a[1];
        }
        for (int k = at + 1; k < line.size() && arc[k] - arc[at] <= WALK_AHEAD; k++) {
            int[] n = line.get(k);
            int floor = groundBelow(g, n[0], n[1], n[2]);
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
        return simulate(g, line, range, close, maxClicks, new double[1]);
    }

    /** As above; {@code walked[0]} gets the blocks of line walked where no click got on. */
    public static List<double[]> simulate(Transmission.Free g, List<int[]> line, double range, double close,
                                          int maxClicks, double[] walked) {
        double[] arc = arc(line);
        List<double[]> out = new ArrayList<>();
        double x = line.get(0)[0] + 0.5, y = line.get(0)[1], z = line.get(0)[2] + 0.5;
        float yaw = 0, pitch = 0;
        int at = 0;
        for (int i = 0; i < maxClicks && arc[arc.length - 1] - arc[at] > close; i++) {
            Choice c = choose(g, line, arc, at, x, y, z, yaw, pitch, range, (a, b) -> true);
            if (c == null) {
                c = choose(g, line, arc, at, x, y + JUMP_HEIGHT, z, yaw, pitch, range, (a, b) -> true);
            }
            if (c == null && g.free((int) Math.floor(x), (int) Math.floor(y) - 1, (int) Math.floor(z))) {
                // Nothing from up here: fall to the floor (as the player would) and look again from there.
                int floor = groundBelow(g, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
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
