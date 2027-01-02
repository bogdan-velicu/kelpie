package io.github.bogdanvelicu.kelpie.util.path;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Builds a {@link NavGraph} from a snapshot of an island's blocks. Slow (tens of seconds for the Dwarven Mines), so it
 * runs offline (the Mines gametest writes the result into the mod's resources), never in a live session.
 *
 * <ol>
 *   <li><b>Cells</b>: every standing spot (feet and head free, something to stand on).</li>
 *   <li><b>Nodes</b>: cells picked greedily so that no two are within {@link #SPACING} blocks horizontally on the
 *       same level.</li>
 *   <li><b>Walk edges</b>: a walking flood from each node up to {@link #WALK_REACH}; every node it reaches is an
 *       edge, priced by the flood.</li>
 *   <li><b>Teleport edges</b>: from launch nodes ({@link #LAUNCH_SPACING} apart), chains of 1 to {@link #MAX_HOPS} Instant Transmission clicks along
 *       {@link #YAWS} x {@link #PITCHES} directions ({@link Transmission}), then the fall. A landing counts only when
 *       aiming {@link #YAW_SLACK} degrees off either way, or starting {@link #START_SLACK} blocks to either side,
 *       lands within a block of it; then a short walk to the nearest node finishes the edge. Per direction only the
 *       most efficient chain (blocks gained per cost) is kept.</li>
 * </ol>
 */
public final class NavGraphBuilder {
    static final int SPACING = 2;
    static final double WALK_REACH = 7.0;
    static final int MAX_HOPS = 4;
    static final int YAWS = 24;
    static final float[] PITCHES = {-30f, -15f, -5f, 5f, 20f};
    static final float YAW_SLACK = 2f;
    static final double START_SLACK = 0.45;
    /** Teleports start only from launch nodes this far apart (a short walk reaches one), keeping the graph small. */
    static final int LAUNCH_SPACING = 4;
    /** Teleports must get at least this far (horizontally) to be worth an edge. */
    static final double MIN_GAIN = 5.0;
    /** How far a landing may be from a node (walking cost). */
    static final double LAND_REACH = 4.0;

    private NavGraphBuilder() {
    }

    public static NavGraph build(String name, BlockSnapshot snap, int minX, int minY, int minZ, int maxX, int maxY,
                                 int maxZ, PathSettings settings, double range, Consumer<String> log) {
        long t0 = System.nanoTime() / 1_000_000;
        PathSettings walk = settings.copy().wallPenalty(0); // edges are priced by length alone
        walk.flight(0, 0).warp(0, 0);
        Pathfinder.Grid g = new Pathfinder.Grid(snap, walk);

        // 1-2. Cells and nodes.
        Long2IntOpenHashMap nodeAt = new Long2IntOpenHashMap();
        nodeAt.defaultReturnValue(-1);
        List<int[]> nodes = new ArrayList<>();
        long cells = 0;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (snap.get(x, 64, z) == null) {
                    continue; // chunk not loaded
                }
                for (int y = minY; y <= maxY; y++) {
                    if (!g.walkable(x, y, z) || !g.floor(x, y, z) || g.water(x, y, z)) {
                        continue;
                    }
                    cells++;
                    if (!nodeNear(nodeAt, x, y, z)) {
                        nodeAt.put(BlockPos.asLong(x, y, z), nodes.size());
                        nodes.add(new int[] {x, y, z});
                    }
                }
            }
        }
        int n = nodes.size();
        log.accept("nav: " + cells + " standing cells, " + n + " nodes (" + (System.nanoTime() / 1_000_000 - t0) + " ms)");

        // 3. Walk edges.
        List<Map<Integer, float[]>> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(new HashMap<>());
        }
        long walkEdges = 0;
        for (int i = 0; i < n; i++) {
            int[] a = nodes.get(i);
            int self = i;
            Map<Integer, float[]> edges = out.get(i);
            Pathfinder.flood(g, a[0], a[1], a[2], WALK_REACH, (x, y, z, c) -> {
                int j = nodeAt.get(BlockPos.asLong(x, y, z));
                if (j >= 0 && j != self) {
                    edges.put(j, new float[] {(float) c, NavGraph.WALK, 0, 0, 0, 0, 0});
                }
                return true;
            });
            walkEdges += edges.size();
        }
        log.accept("nav: " + walkEdges + " walk edges (" + (System.nanoTime() / 1_000_000 - t0) + " ms)");

        // 4. Teleport edges.
        Transmission.Free free = (x, y, z) -> (g.flags(x, y, z) & BlockClass.PASSABLE) != 0;
        Long2LongOpenHashMap landNode = new Long2LongOpenHashMap(); // landing cell -> node << 32 | cost bits
        landNode.defaultReturnValue(Long.MIN_VALUE);
        long tpEdges = 0;
        long chains = 0;
        Long2IntOpenHashMap launchAt = new Long2IntOpenHashMap();
        int launches = 0;
        for (int i = 0; i < n; i++) {
            int[] a = nodes.get(i);
            if (near(launchAt, a[0], a[1], a[2], LAUNCH_SPACING)) {
                continue;
            }
            launchAt.put(BlockPos.asLong(a[0], a[1], a[2]), i);
            launches++;
            double feet = a[1] - 1 + BlockClass.top(snap.get(a[0], a[1] - 1, a[2]));
            double sx = a[0] + 0.5;
            double sz = a[2] + 0.5;
            Map<Integer, float[]> edges = out.get(i);
            for (int yi = 0; yi < YAWS; yi++) {
                float yaw = yi * (360f / YAWS);
                double bestScore = 0;
                int bestJ = -1;
                float[] bestEdge = null;
                long bestLand = 0;
                double[] d0 = Transmission.dir(yaw, 0);
                double px = d0[2];
                double pz = -d0[0]; // perpendicular, horizontal
                for (float pitch : PITCHES) {
                    int[][] nominal = Transmission.chain(free, sx, feet, sz, yaw, pitch, range, MAX_HOPS);
                    chains++;
                    if (nominal.length == 0) {
                        continue;
                    }
                    int[][][] variants = {
                            Transmission.chain(free, sx, feet, sz, yaw - YAW_SLACK, pitch, range, MAX_HOPS),
                            Transmission.chain(free, sx, feet, sz, yaw + YAW_SLACK, pitch, range, MAX_HOPS),
                            Transmission.chain(free, sx + px * START_SLACK, feet, sz + pz * START_SLACK, yaw, pitch, range, MAX_HOPS),
                            Transmission.chain(free, sx - px * START_SLACK, feet, sz - pz * START_SLACK, yaw, pitch, range, MAX_HOPS),
                    };
                    chains += 4;
                    for (int k = 1; k <= nominal.length; k++) {
                        int[] l = nominal[k - 1];
                        if (Math.hypot(l[0] - a[0], l[2] - a[2]) < MIN_GAIN) {
                            continue;
                        }
                        int ly = g.landing(l[0], l[1], l[2]);
                        if (ly == Integer.MIN_VALUE || g.water(l[0], ly, l[2])) {
                            continue;
                        }
                        if (!robust(g, variants, k, l[0], ly, l[2])) {
                            continue;
                        }
                        long ln = landNode(g, nodeAt, landNode, l[0], ly, l[2]);
                        if (ln == Long.MIN_VALUE) {
                            continue;
                        }
                        int j = (int) (ln >> 32);
                        if (j == i) {
                            continue;
                        }
                        double walkOn = Float.intBitsToFloat((int) ln);
                        double fall = Math.max(0, l[1] - ly);
                        double c = k * NavGraph.HOP_COST + PathSettings.fallTicks(fall) * PathSettings.BLOCKS_PER_TICK
                                + NavGraph.LAND_COST + walkOn;
                        double score = Math.hypot(l[0] - a[0], l[2] - a[2]) / c;
                        if (score > bestScore) {
                            bestScore = score;
                            bestJ = j;
                            bestEdge = new float[] {(float) c, NavGraph.TELEPORT, yaw, pitch, k, 0, 0};
                            bestLand = BlockPos.asLong(l[0], ly, l[2]);
                        }
                    }
                }
                if (bestEdge != null) {
                    float[] old = edges.get(bestJ);
                    if (old == null || (old[1] == NavGraph.TELEPORT && bestEdge[0] < old[0])
                            || (old[1] == NavGraph.WALK && bestEdge[0] < old[0] - 2)) {
                        if (old == null || old[1] == NavGraph.WALK) {
                            tpEdges++;
                        }
                        edges.put(bestJ, bestEdge);
                        landOf.put(edgeKey(i, bestJ), bestLand);
                    }
                }
            }
        }
        log.accept("nav: " + tpEdges + " teleport edges from " + launches + " launch nodes, " + chains + " chains ("
                + (System.nanoTime() / 1_000_000 - t0) + " ms)");

        // 5. Pack.
        int[] nx = new int[n];
        int[] ny = new int[n];
        int[] nz = new int[n];
        int[] first = new int[n + 1];
        int m = 0;
        for (int i = 0; i < n; i++) {
            nx[i] = nodes.get(i)[0];
            ny[i] = nodes.get(i)[1];
            nz[i] = nodes.get(i)[2];
            m += out.get(i).size();
            first[i + 1] = m;
        }
        int[] to = new int[m];
        float[] cost = new float[m];
        byte[] type = new byte[m];
        float[] yaw = new float[m];
        float[] pitch = new float[m];
        byte[] hops = new byte[m];
        long[] land = new long[m];
        int e = 0;
        for (int i = 0; i < n; i++) {
            for (Map.Entry<Integer, float[]> en : out.get(i).entrySet()) {
                float[] v = en.getValue();
                to[e] = en.getKey();
                cost[e] = v[0];
                type[e] = (byte) v[1];
                if (type[e] == NavGraph.TELEPORT) {
                    yaw[e] = v[2];
                    pitch[e] = v[3];
                    hops[e] = (byte) v[4];
                    land[e] = landOf.get(edgeKey(i, en.getKey()));
                }
                e++;
            }
        }
        landOf.clear();
        log.accept("nav: built " + n + " nodes, " + m + " edges in " + (System.nanoTime() / 1_000_000 - t0) + " ms");
        return new NavGraph(name, range, nx, ny, nz, first, to, cost, type, yaw, pitch, hops, land);
    }

    /** Teleport landings per (from, to) edge while building. */
    private static final Map<Long, Long> landOf = new HashMap<>();

    private static long edgeKey(int i, int j) {
        return ((long) i << 32) | (j & 0xffffffffL);
    }

    private static boolean near(Long2IntOpenHashMap at, int x, int y, int z, int r) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (at.containsKey(BlockPos.asLong(x + dx, y + dy, z + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean nodeNear(Long2IntOpenHashMap nodeAt, int x, int y, int z) {
        for (int dx = -SPACING; dx <= SPACING; dx++) {
            for (int dz = -SPACING; dz <= SPACING; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (nodeAt.containsKey(BlockPos.asLong(x + dx, y + dy, z + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Every variant chain's k-th hop, after its fall, lands within a block of (x, y, z). */
    private static boolean robust(Pathfinder.Grid g, int[][][] variants, int k, int x, int y, int z) {
        for (int[][] v : variants) {
            if (v.length < k) {
                return false;
            }
            int[] l = v[k - 1];
            if (Math.abs(l[0] - x) > 1 || Math.abs(l[2] - z) > 1) {
                return false;
            }
            int ly = g.landing(l[0], l[1], l[2]);
            if (ly != y) {
                return false;
            }
        }
        return true;
    }

    /** Nearest node by walking from a landing cell (node in the high 32 bits, the cost as float bits in the low), or MIN_VALUE. Cached. */
    private static long landNode(Pathfinder.Grid g, Long2IntOpenHashMap nodeAt, Long2LongOpenHashMap cache,
                                 int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        long c = cache.get(key);
        if (c != Long.MIN_VALUE || cache.containsKey(key)) {
            return c;
        }
        long[] found = {Long.MIN_VALUE};
        Pathfinder.flood(g, x, y, z, LAND_REACH, (cx, cy, cz, cost) -> {
            int j = nodeAt.get(BlockPos.asLong(cx, cy, cz));
            if (j >= 0) {
                found[0] = ((long) j << 32) | (Float.floatToIntBits((float) cost) & 0xffffffffL);
                return false;
            }
            return true;
        });
        cache.put(key, found[0]);
        return found[0];
    }
}
