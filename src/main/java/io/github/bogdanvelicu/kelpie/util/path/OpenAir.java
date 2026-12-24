package io.github.bogdanvelicu.kelpie.util.path;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;

/**
 * The line through open air to a destination, straight wherever nothing is in the way: any block the body fits in counts
 * (floor or not), moves go in all 26 directions, and blocks hugging a wall cost more, so the line keeps to the middle of
 * tunnels and away from ledges, where clicks have room. It is no way to travel by itself: it crosses caverns in mid-air
 * and climbs shafts, and shows {@link TravelPlanner} which way flying could go.
 */
final class OpenAir {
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

    private OpenAir() {
    }

    private static boolean body(BlockSnapshot.Lookup w, int x, int y, int z) {
        return cell(w, x, y, z) && cell(w, x, y + 1, z);
    }

    /** Whether a body at (x, y, z) has open blocks on all four sides at both heights: room for a click's line. */
    private static boolean roomy(BlockSnapshot.Lookup w, int x, int y, int z) {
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

    private static boolean cell(BlockSnapshot.Lookup w, int x, int y, int z) {
        int c = BlockClass.of(w.at(x, y, z));
        return (c & BlockClass.PASSABLE) != 0 && (c & (BlockClass.LAVA | BlockClass.DANGER)) == 0;
    }

    /**
     * Extra cost of a body at (x, y, z) for how close blocks are: {@link #WALL_COST} with one right beside it (at either
     * height) or above the head, {@link #CORNER_COST} with one only at a diagonal, else nothing. A floor right below
     * is fine (the line may run along the ground).
     */
    private static float closeness(BlockSnapshot.Lookup w, int x, int y, int z) {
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
    static List<int[]> route(BlockSnapshot.Lookup w, int[] from, int[] to, BooleanSupplier cancelled) {
        return route(w, from, to, MAX_NANOS, cancelled);
    }

    static List<int[]> route(BlockSnapshot.Lookup w, int[] from, int[] to, long nanos, BooleanSupplier cancelled) {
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
        long deadline = System.nanoTime() + nanos;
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
    static List<int[]> smooth(BlockSnapshot.Lookup w, List<int[]> line, int[] from, int[] to) {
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
    private static boolean straight(BlockSnapshot.Lookup w, int[] a, int[] b, int[] from, int[] to) {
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
    static int[] box(int[] from, int[] to) {
        return new int[] {Math.min(from[0], to[0]) - MARGIN_XZ, Math.min(from[1], to[1]) - MARGIN_Y,
                Math.min(from[2], to[2]) - MARGIN_XZ, Math.max(from[0], to[0]) + MARGIN_XZ,
                Math.max(from[1], to[1]) + MARGIN_Y, Math.max(from[2], to[2]) + MARGIN_XZ};
    }

    /** Blocks explored by the last {@link #route} (for tests and the debug log). */
    static volatile int lastExplored;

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
    static double[] arc(List<int[]> line) {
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
}
