package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.Kelpie;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/**
 * A* pathfinder over the client world.
 *
 * <h2>Movement model</h2>
 * A node is a <b>feet</b> block position. It is walkable when the feet and head blocks are passable and
 * the block below is a floor (or the feet are in water). From a node the search may: walk to any of the
 * 4 neighbours, or a diagonal one when both side cells are clear (no corner cutting); <b>ascend</b> one
 * block (a jump; needs headroom above the current node); <b>descend</b> up to {@link PathSettings#maxFall}
 * blocks; <b>gap-jump</b> a one-block hole to the same level; and swim up/down in water. A rise of at most
 * {@link PathSettings#stepHeight} (onto a slab, a stair from its low side, or a whole block with an Autostep Talisman) is a <b>step</b>, walked without jumping; jumps, climbs and
 * drops cost what they really take ({@link TravelClock}): a fast player goes a long way round before climbing. With {@link PathSettings#flightRange} set, {@link TravelPlanner} plans running and
 * teleporting together and takes this search's way on foot when that is as fast. Water, lava and
 * danger blocks add cost (lava is forbidden unless allowed). Ladders, vines, doors that need opening,
 * parkour beyond one-block gaps, and block breaking/placing are not modelled.
 *
 * <h2>Threading</h2>
 * {@link #findAsync} copies the blocks the search may read into a {@link BlockSnapshot} on the calling
 * (client) thread, then runs the search on a single background thread and completes the future there —
 * consume results on the client tick (e.g. poll {@code future.isDone()}, as {@link PathExecutor} does),
 * never touch Minecraft state from a {@code thenAccept} callback. Cancel with
 * {@code future.cancel(false)}; the search notices within a few hundred expansions. {@link #find} does the
 * same synchronously (tests, tiny searches).
 *
 * <p>Limits: {@link PathSettings#maxNodes}, {@link PathSettings#timeoutMs} and the region bounds
 * ({@link PathSettings#maxRange}); with {@link PathSettings#allowPartial} a limit returns the path to the
 * explored node nearest the goal.
 */
public final class Pathfinder {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Kelpie-Pathfinder");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });

    private static final int[][] DIRS = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private Pathfinder() {
    }

    // --- public API ------------------------------------------------------------------------------

    /**
     * Search from {@code start} (feet position) to {@code goal} in the background. Must be called on the
     * client thread. The future is never completed exceptionally: errors become {@code FAILED} results.
     */
    public static CompletableFuture<PathResult> findAsync(BlockPos start, Goal goal, PathSettings settings) {
        CompletableFuture<PathResult> future = new CompletableFuture<>();
        long t0 = System.nanoTime();
        PathSettings s = settings == null ? new PathSettings() : settings.copy();
        BlockSnapshot snap = snapshot(start, goal, s);
        if (snap == null) {
            future.complete(PathResult.failed("no world", 0, 0));
            return future;
        }
        Goal fixed = goal.forSearch();
        EXECUTOR.execute(() -> {
            if (future.isDone()) {
                return;
            }
            PathResult r;
            try {
                r = TravelPlanner.plan(snap, start, fixed, s, future::isCancelled, t0);
            } catch (Throwable t) {
                Kelpie.LOGGER.error("Pathfinder search failed", t);
                r = PathResult.failed("error: " + t, 0, (System.nanoTime() - t0) / 1_000_000);
            }
            future.complete(r);
        });
        return future;
    }

    /** Runs {@code r} on the pathfinder thread (searches run one at a time there). */
    static void runAsync(Runnable r) {
        EXECUTOR.execute(r);
    }

    /** Synchronous search on the calling thread (client thread: it snapshots first). */
    public static PathResult find(BlockPos start, Goal goal, PathSettings settings) {
        long t0 = System.nanoTime();
        PathSettings s = settings == null ? new PathSettings() : settings.copy();
        BlockSnapshot snap = snapshot(start, goal, s);
        if (snap == null) {
            return PathResult.failed("no world", 0, 0);
        }
        return TravelPlanner.plan(snap, start, goal.forSearch(), s, () -> false, t0);
    }

    /** Whether {@link #playerStart} is a place to walk from: on something, in water, or with a floor close below. */
    static boolean floorKnown() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        BlockPos at = playerStart();
        if (p == null || at == null || p.onGround() || p.isInWater() || p.onClimbable()) {
            return true;
        }
        int flags = BlockClass.of(mc.level.getBlockState(at.below()));
        return BlockClass.has(flags, BlockClass.STANDABLE) || BlockClass.has(flags, BlockClass.WATER);
    }

    /**
     * The local player's feet node: the block their feet occupy when standing (a bottom slab's top counts
     * as the block above it); while airborne, the first walkable node within 4 blocks below.
     */
    public static BlockPos playerStart() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            return null;
        }
        int x = (int) Math.floor(p.getX());
        int z = (int) Math.floor(p.getZ());
        int y = (int) Math.floor(p.getY() + (p.onGround() ? 0.5 : 0.0));
        if (p.onGround() || p.isInWater()) {
            return beside(mc.level, new BlockPos(x, y, z), p.position());
        }
        for (int d = 0; d <= 4; d++) {
            BlockPos below = new BlockPos(x, y - d - 1, z);
            int flags = BlockClass.of(mc.level.getBlockState(below));
            if (BlockClass.has(flags, BlockClass.STANDABLE) || BlockClass.has(flags, BlockClass.WATER)) {
                return new BlockPos(x, y - d, z);
            }
        }
        return new BlockPos(x, y, z);
    }

    /**
     * Where a player at {@code feet} in {@code at} stands: {@code at}, unless that is taken by a fence or the like they
     * stand against. No way leads through that, so it is the place next to it that they are partly in.
     */
    static BlockPos beside(BlockGetter level, BlockPos at, Vec3 feet) {
        if (BlockClass.has(BlockClass.of(level.getBlockState(at)), BlockClass.PASSABLE)) {
            return at;
        }
        BlockPos best = at;
        double least = Double.MAX_VALUE;
        for (int x = (int) Math.floor(feet.x - 0.3); x <= (int) Math.floor(feet.x + 0.3); x++) {
            for (int z = (int) Math.floor(feet.z - 0.3); z <= (int) Math.floor(feet.z + 0.3); z++) {
                BlockPos c = new BlockPos(x, at.getY(), z);
                double d = Math.hypot(x + 0.5 - feet.x, z + 0.5 - feet.z);
                if (d < least && BlockClass.has(BlockClass.of(level.getBlockState(c)), BlockClass.PASSABLE)
                        && BlockClass.has(BlockClass.of(level.getBlockState(c.above())), BlockClass.PASSABLE)
                        && BlockClass.has(BlockClass.of(level.getBlockState(c.below())), BlockClass.STANDABLE)) {
                    least = d;
                    best = c;
                }
            }
        }
        return best;
    }

    // --- snapshot --------------------------------------------------------------------------------

    private static BlockSnapshot snapshot(BlockPos start, Goal goal, PathSettings s) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || start == null || goal == null) {
            return null;
        }
        BlockPos hint = goal.hint() == null ? start : goal.hint();
        Area a = area(start, hint, s);
        double dist = Math.hypot(hint.getX() - start.getX(), hint.getZ() - start.getZ());
        int vm = Math.max(Math.max(s.verticalMargin, Math.max(s.maxFall, s.maxJump) + 3), Math.min(64, (int) (dist / 4)));
        if (s.flightRange > 0) {
            vm = Math.max(vm, 3 * s.flightRange); // room to climb over what is in the way, and to fall
        }
        int minY = Math.min(start.getY(), hint.getY()) - vm;
        int maxY = Math.max(start.getY(), hint.getY()) + vm;
        return BlockSnapshot.capture(level, a.minX(), minY, a.minZ(), a.maxX(), maxY, a.maxZ(), s.memory);
    }

    /** The ground a search may cover (block coordinates, inclusive). */
    record Area(int minX, int maxX, int minZ, int maxZ) {
    }

    static Area area(BlockPos start, BlockPos hint, PathSettings s) {
        // Long routes detour more (around walls, up and down levels), so the box grows with the distance.
        double dist = Math.hypot(hint.getX() - start.getX(), hint.getZ() - start.getZ());
        int m = Math.max(s.horizontalMargin, (int) (dist / 3));
        return new Area(Math.max(Math.min(start.getX(), hint.getX()) - m, start.getX() - s.maxRange),
                Math.min(Math.max(start.getX(), hint.getX()) + m, start.getX() + s.maxRange),
                Math.max(Math.min(start.getZ(), hint.getZ()) - m, start.getZ() - s.maxRange),
                Math.min(Math.max(start.getZ(), hint.getZ()) + m, start.getZ() + s.maxRange));
    }

    // --- search ----------------------------------------------------------------------------------

    private static final class Node {
        final int x;
        final int y;
        final int z;
        double g = Double.MAX_VALUE;
        double h;
        Node parent;
        PathNode.Move move = PathNode.Move.START;
        boolean closed;

        Node(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private record Open(Node node, double f, double g) {
    }

    /** The A* core; pure function of the snapshot. */
    static PathResult search(BlockSnapshot snap, BlockPos start, Goal goal, PathSettings s,
                             BooleanSupplier cancelled, long t0) {
        return search(new Grid(snap, s), start, goal, s, cancelled, t0);
    }

    static PathResult search(Grid grid, BlockPos start, Goal goal, PathSettings s, BooleanSupplier cancelled, long t0) {
        Long2ObjectOpenHashMap<Node> nodes = new Long2ObjectOpenHashMap<>();
        PriorityQueue<Open> open = new PriorityQueue<>((a, b) -> {
            int c = Double.compare(a.f, b.f);
            return c != 0 ? c : Double.compare(b.g, a.g); // deeper first on ties
        });
        Node startNode = new Node(start.getX(), start.getY(), start.getZ());
        startNode.g = 0;
        startNode.h = goal.heuristic(startNode.x, startNode.y, startNode.z);
        nodes.put(BlockPos.asLong(startNode.x, startNode.y, startNode.z), startNode);
        open.add(new Open(startNode, startNode.h * s.heuristicWeight, 0));
        Node best = startNode;
        int explored = 0;
        long deadline = t0 + s.timeoutMs * 1_000_000L;
        List<Edge> edges = new ArrayList<>(16);
        String limit = null;

        while (!open.isEmpty()) {
            Open o = open.poll();
            Node n = o.node;
            if (n.closed || o.g > n.g) {
                continue;
            }
            n.closed = true;
            if (goal.isEnd(n.x, n.y, n.z)) {
                return new PathResult(PathResult.Status.FOUND, straighten(grid, build(n)), explored, ms(t0), "");
            }
            if (n.h < best.h || (n.h == best.h && n.g < best.g)) {
                best = n;
            }
            explored++;
            if (explored >= s.maxNodes) {
                limit = "node limit (" + s.maxNodes + ")";
                break;
            }
            if ((explored & 255) == 0) {
                if (cancelled.getAsBoolean()) {
                    return new PathResult(PathResult.Status.CANCELLED, List.of(), explored, ms(t0), "cancelled");
                }
                if (System.nanoTime() > deadline) {
                    limit = "time limit (" + s.timeoutMs + " ms)";
                    break;
                }
            }
            edges.clear();
            grid.neighbours(n.x, n.y, n.z, edges);
            for (Edge e : edges) {
                long key = BlockPos.asLong(e.x, e.y, e.z);
                Node m = nodes.get(key);
                if (m == null) {
                    m = new Node(e.x, e.y, e.z);
                    m.h = goal.heuristic(e.x, e.y, e.z);
                    nodes.put(key, m);
                } else if (m.closed) {
                    continue;
                }
                double g = n.g + e.cost;
                if (g < m.g) {
                    m.g = g;
                    m.parent = n;
                    m.move = e.move;
                    open.add(new Open(m, g + m.h * s.heuristicWeight, g));
                }
            }
        }
        if (limit == null) {
            limit = "goal unreachable in the loaded area";
        }
        if (s.allowPartial && best != startNode) {
            return new PathResult(PathResult.Status.PARTIAL, build(best), explored, ms(t0), limit);
        }
        return PathResult.failed(limit, explored, ms(t0));
    }

    /** Walk points skipped over at most this far ahead (nodes) when straightening. */
    static final int STRAIGHTEN_AHEAD = 40;

    /**
     * The route with its zigzags pulled straight: from each kept point, the in-between walk points are dropped up to
     * the farthest one that a straight line reaches over walkable, level or gently sloping ground the whole player's width
     * (no fluids, no gaps), and only where that line costs no more than the walk it replaces: a line pulled tight around
     * a bend would run along its inner wall. A block grid gives staircase diagonals and small detours; players walk
     * straight lines.
     */
    static List<PathNode> straighten(Grid g, List<PathNode> path) {
        if (path.size() < 3) {
            return path;
        }
        List<PathNode> out = new ArrayList<>();
        out.add(path.get(0));
        int i = 0;
        while (i < path.size() - 1) {
            PathNode a = path.get(i);
            int best = i + 1;
            List<PathNode> slope = null; // the straight way to it when it is on another level
            int levels = 0; // changes of level on the walk from a to path[k]
            double walked = 0; // cost of the walk from a to path[k] as it is
            for (int k = i + 1; k < Math.min(path.size(), i + STRAIGHTEN_AHEAD); k++) {
                PathNode b = path.get(k);
                if (!WalkSteer.walkLike(path, k)) {
                    break;
                }
                walked += g.lineCost(path.get(k - 1), b);
                levels += b.y() == path.get(k - 1).y() ? 0 : 1;
                if (levels == 0) {
                    if (k > i + 1 && straight(g, a, b) && g.lineCost(a, b) <= walked + STRAIGHTEN_SLACK) {
                        best = k;
                    }
                } else if (k > i + 1) {
                    List<PathNode> way = slope(g, a, b, levels, walked + STRAIGHTEN_SLACK);
                    if (way != null) {
                        best = k;
                        slope = way;
                    }
                }
            }
            if (slope != null) {
                out.addAll(slope);
                i = best;
                continue;
            }
            PathNode b = path.get(best);
            out.add(best > i + 1 ? new PathNode(b.x(), b.y(), b.z(), PathNode.Move.WALK) : b);
            i = best;
        }
        return out;
    }

    /**
     * The straight walk from {@code a} to {@code b} over ground that rises or falls a level at a time, as nodes on that
     * line before and after each change of level (without {@code a}), or null: when the whole width of the player does
     * not have ground there, it changes level more than {@code levels} times, or costs more than {@code most}.
     */
    static List<PathNode> slope(Grid g, PathNode a, PathNode b, int levels, double most) {
        double dx = b.x() - a.x();
        double dz = b.z() - a.z();
        double len = Math.hypot(dx, dz);
        if (len < 1e-6 || len > most) {
            return null;
        }
        List<PathNode> out = new ArrayList<>();
        int px = a.x();
        int py = a.y();
        int pz = a.z();
        int changes = 0;
        double cost = 0;
        double step = 0.2;
        for (double t = step; t < len + step; t += step) {
            double at = Math.min(t, len);
            double cx = a.x() + 0.5 + dx * at / len;
            double cz = a.z() + 0.5 + dz * at / len;
            int x = (int) Math.floor(cx);
            int z = (int) Math.floor(cz);
            int y = py;
            if (x != px || z != pz) {
                y = g.level(px, py, pz, x, z);
                if (y == Integer.MIN_VALUE) {
                    return null;
                }
                if (y != py) {
                    if (++changes > levels) {
                        return null;
                    }
                    if (px != a.x() || pz != a.z()) {
                        out.add(new PathNode(px, py, pz, PathNode.Move.WALK));
                    }
                    out.add(new PathNode(x, y, z, y > py ? PathNode.Move.STEP : PathNode.Move.DESCEND));
                }
            }
            for (int side = -1; side <= 1; side += 2) {
                int sx = (int) Math.floor(cx + dz / len * 0.3 * side);
                int sz = (int) Math.floor(cz - dx / len * 0.3 * side);
                if ((sx != x || sz != z) && g.level(x, y, z, sx, sz) == Integer.MIN_VALUE) {
                    return null;
                }
            }
            if (g.water(x, y, z) || g.penalty(x, y, z) > 0) {
                return null;
            }
            cost += (at - t + step) * (1 + g.closeness(x, y, z));
            if (cost > most) {
                return null;
            }
            px = x;
            py = y;
            pz = z;
        }
        if (py != b.y()) {
            return null;
        }
        PathNode last = out.isEmpty() ? a : out.getLast();
        if (last.x() != b.x() || last.z() != b.z()) {
            out.add(new PathNode(b.x(), b.y(), b.z(), PathNode.Move.WALK));
        } else if (last.move() == PathNode.Move.WALK) {
            out.removeLast();
            out.add(new PathNode(b.x(), b.y(), b.z(), PathNode.Move.WALK));
        }
        return out;
    }

    /** A straight line may cost this much more (blocks) than the walk it replaces: one line beats two for a hair. */
    static final double STRAIGHTEN_SLACK = 0.25;

    /** Whether the straight walk from {@code a} to {@code b} (same level) is on walkable, harmless ground throughout. */
    static boolean straight(Grid g, PathNode a, PathNode b) {
        double dx = b.x() - a.x();
        double dz = b.z() - a.z();
        double len = Math.hypot(dx, dz);
        if (len < 1e-6) {
            return true;
        }
        double ux = dx / len;
        double uz = dz / len;
        for (double t = 0; t <= len; t += 0.2) {
            for (double side = -0.3; side <= 0.31; side += 0.3) {
                int x = (int) Math.floor(a.x() + 0.5 + ux * t + uz * side);
                int z = (int) Math.floor(a.z() + 0.5 + uz * t - ux * side);
                if (!g.walkable(x, a.y(), z) || g.water(x, a.y(), z) || g.penalty(x, a.y(), z) > 0) {
                    return false;
                }
            }
        }
        return true;
    }

    private static List<PathNode> build(Node end) {
        List<PathNode> out = new ArrayList<>();
        for (Node n = end; n != null; n = n.parent) {
            out.add(new PathNode(n.x, n.y, n.z, n.move));
        }
        Collections.reverse(out);
        return out;
    }

    static long ms(long t0) {
        return (System.nanoTime() - t0) / 1_000_000;
    }

    // --- movement rules --------------------------------------------------------------------------

    record Edge(int x, int y, int z, double cost, PathNode.Move move) {
    }

    /** A cell reached by {@link #flood} and its walking cost. */
    @FunctionalInterface
    interface CellVisitor {
        /** Return false to stop the flood. */
        boolean visit(int x, int y, int z, double cost);
    }

    /**
     * Cheapest walking cost from (x, y, z) to every cell within {@code maxCost}, cheapest first (Dijkstra over the
     * same moves as the search).
     */
    static void flood(Grid g, int x, int y, int z, double maxCost, CellVisitor v) {
        it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap best = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
        best.defaultReturnValue(Double.MAX_VALUE);
        PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[3], b[3]));
        open.add(new double[] {x, y, z, 0});
        best.put(BlockPos.asLong(x, y, z), 0);
        List<Edge> edges = new ArrayList<>(16);
        while (!open.isEmpty()) {
            double[] o = open.poll();
            int cx = (int) o[0];
            int cy = (int) o[1];
            int cz = (int) o[2];
            if (o[3] > best.get(BlockPos.asLong(cx, cy, cz))) {
                continue;
            }
            if (!v.visit(cx, cy, cz, o[3])) {
                return;
            }
            edges.clear();
            g.neighbours(cx, cy, cz, edges);
            for (Edge e : edges) {
                double c = o[3] + e.cost();
                if (c > maxCost) {
                    continue;
                }
                long k = BlockPos.asLong(e.x(), e.y(), e.z());
                if (c < best.get(k)) {
                    best.put(k, c);
                    open.add(new double[] {e.x(), e.y(), e.z(), c});
                }
            }
        }
    }

    /** Movement rules over a snapshot. */
    static class Grid {
        final BlockSnapshot snap;
        final PathSettings s;
        /** {@link BlockClass} flags of the blocks looked at so far plus one (0 = not yet), a section at a time. */
        private final Long2ObjectOpenHashMap<byte[]> seen = new Long2ObjectOpenHashMap<>();
        private byte[] section;
        private long sectionKey = Long.MIN_VALUE;

        Grid(BlockSnapshot snap, PathSettings s) {
            this.snap = snap;
            this.s = s;
        }

        int flags(int x, int y, int z) {
            long k = BlockPos.asLong(x >> 4, y >> 4, z >> 4);
            if (k != sectionKey) {
                section = seen.computeIfAbsent(k, i -> new byte[4096]);
                sectionKey = k;
            }
            int i = (y & 15) << 8 | (z & 15) << 4 | x & 15;
            int f = section[i];
            if (f == 0) {
                f = BlockClass.of(snap.get(x, y, z)) + 1;
                section[i] = (byte) f;
            }
            return f - 1;
        }

        /** Free for a teleport: anything the body passes (water and lava too; the landing check rejects lava). */
        final Transmission.Free free = (x, y, z) -> (flags(x, y, z) & BlockClass.PASSABLE) != 0;

        boolean passable(int x, int y, int z) {
            int f = flags(x, y, z);
            if ((f & BlockClass.PASSABLE) == 0) {
                return false;
            }
            if ((f & BlockClass.LAVA) != 0 && !s.allowLava) {
                return false;
            }
            return (f & BlockClass.WATER) == 0 || s.allowWater;
        }

        boolean body(int x, int y, int z) {
            return passable(x, y, z) && passable(x, y + 1, z);
        }

        boolean floor(int x, int y, int z) {
            return (flags(x, y - 1, z) & BlockClass.STANDABLE) != 0;
        }

        boolean water(int x, int y, int z) {
            return (flags(x, y, z) & BlockClass.WATER) != 0;
        }

        boolean walkable(int x, int y, int z) {
            return body(x, y, z) && (floor(x, y, z) || water(x, y, z));
        }

        /** Extra cost of standing at a node (fluids, danger). */
        double penalty(int x, int y, int z) {
            int feet = flags(x, y, z);
            int head = flags(x, y + 1, z);
            int below = flags(x, y - 1, z);
            double p = 0;
            if (((feet | head) & BlockClass.WATER) != 0) {
                p += s.waterPenalty;
            }
            if (((feet | head) & BlockClass.LAVA) != 0) {
                p += s.lavaPenalty;
            }
            if (((feet | head | below) & BlockClass.DANGER) != 0) {
                p += s.dangerPenalty;
            }
            return p * s.scale();
        }

        void add(List<Edge> out, int x, int y, int z, double base, PathNode.Move move) {
            double beside = move == PathNode.Move.DIAGONAL ? 1.41421356 * closeness(x, y, z) : closeness(x, y, z);
            out.add(new Edge(x, y, z, base + penalty(x, y, z) + beside, move));
        }

        /** Share of {@link PathSettings#wallPenalty} at one, two and three blocks from a wall or a drop. */
        private static final double[] CLOSE = {1, 0.4, 0.15};
        private static final byte UNKNOWN = -1;
        private final it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap sides = new it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap();
        private final it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap near = new it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap();

        {
            sides.defaultReturnValue(UNKNOWN);
            near.defaultReturnValue(UNKNOWN);
        }

        /**
         * Extra cost per block walked at (x, y, z) for the nearest wall or drop beside it. Drops count too: with walls
         * alone, a way along a cliff would move from the rock to the edge.
         */
        double closeness(int x, int y, int z) {
            if (s.wallPenalty <= 0) {
                return 0;
            }
            long k = BlockPos.asLong(x, y, z);
            byte d = near.get(k);
            if (d == UNKNOWN) {
                d = (byte) nearestSide(x, y, z);
                near.put(k, d);
            }
            return d > CLOSE.length ? 0 : s.wallPenalty * CLOSE[d - 1];
        }

        /** Blocks to the nearest wall or drop around a node, 1 to 3; 4 = none that close. */
        private int nearestSide(int x, int y, int z) {
            for (int d = 1; d <= CLOSE.length; d++) {
                if (side(x + d, y, z) || side(x - d, y, z) || side(x, y, z + d) || side(x, y, z - d)) {
                    return d;
                }
                // Diagonals are 1.4 times as far: those one off count with the straight ones two off.
                if (d > 1 && (side(x + d - 1, y, z + d - 1) || side(x - d + 1, y, z - d + 1)
                        || side(x + d - 1, y, z - d + 1) || side(x - d + 1, y, z + d - 1))) {
                    return d;
                }
            }
            return CLOSE.length + 1;
        }

        /** A wall (something at head height, or too high to step on) or a drop of over three blocks. Steps are neither. */
        private boolean side(int x, int y, int z) {
            long k = BlockPos.asLong(x, y, z);
            byte v = sides.get(k);
            if (v == UNKNOWN) {
                boolean wall;
                int feet = flags(x, y, z);
                if ((flags(x, y + 1, z) & BlockClass.PASSABLE) == 0) {
                    wall = true;
                } else if ((feet & BlockClass.PASSABLE) == 0) {
                    wall = (feet & BlockClass.STANDABLE) == 0; // a fence; a block to step up on is no wall
                } else {
                    wall = true;
                    for (int down = 0; down <= 3 && wall; down++) {
                        wall = !floor(x, y - down, z) && !water(x, y - down, z);
                    }
                }
                v = (byte) (wall ? 1 : 0);
                sides.put(k, v);
            }
            return v == 1;
        }

        /** Cost of walking the straight line between two nodes on one level, with what is beside it. */
        double lineCost(PathNode a, PathNode b) {
            double dx = b.x() - a.x();
            double dz = b.z() - a.z();
            double len = Math.hypot(dx, dz);
            if (s.wallPenalty <= 0 || len < 1e-6) {
                return len;
            }
            int n = Math.max(1, (int) Math.ceil(len / 0.5));
            double beside = 0;
            for (int i = 0; i < n; i++) {
                double t = (i + 0.5) / n;
                beside += closeness((int) Math.floor(a.x() + 0.5 + dx * t), a.y(), (int) Math.floor(a.z() + 0.5 + dz * t));
            }
            return len + len * beside / n;
        }

        /** Extra cost of a jump landing {@code rise} blocks up, at least {@link PathSettings#jumpPenalty} per block. */
        double jumpCost(int rise) {
            return Math.max(s.jumpPenalty * rise, s.blocks(TravelClock.climb(s, rise)));
        }

        /** Extra cost of dropping {@code fall} blocks. */
        double fallCost(int fall) {
            return Math.max(s.fallPenaltyPerBlock * fall, s.blocks(TravelClock.drop(fall)));
        }

        /** The feet level a fall from (x, y, z) ends on, or MIN_VALUE (no floor within the fall limit, or lava). */
        int landing(int x, int y, int z) {
            for (int yy = y; yy >= y - s.flightMaxFall; yy--) {
                if (!passable(x, yy, z)) {
                    return Integer.MIN_VALUE;
                }
                if ((floor(x, yy, z) || water(x, yy, z)) && body(x, yy, z)) {
                    return yy;
                }
            }
            return Integer.MIN_VALUE;
        }

        /** Free as it is (cost 0), diggable (its cost), or -1. */
        private double open(int x, int y, int z) {
            return passable(x, y, z) ? 0 : s.dig.allows(snap, x, y, z) ? DigRule.COST * s.scale() : -1;
        }

        /** Steps straight ahead, one up or one down that need digging. The walker works out the blocks itself. */
        private void digs(int x, int y, int z, int dx, int dz, List<Edge> out) {
            int nx = x + dx;
            int nz = z + dz;
            double[] c = new double[4]; // the column ahead, from a block below the feet to one above the head
            for (int i = 0; i < 4; i++) {
                c[i] = open(nx, y - 1 + i, nz);
            }
            if (c[1] < 0 && c[2] < 0) {
                return;
            }
            if (c[1] >= 0 && c[2] >= 0 && c[1] + c[2] > 0 && floor(nx, y, nz)) {
                add(out, nx, y, nz, 1 + c[1] + c[2], PathNode.Move.WALK);
            }
            if (c[2] >= 0 && c[3] >= 0 && floor(nx, y + 1, nz)) {
                double over = open(x, y + 2, z);
                if (over >= 0 && over + c[2] + c[3] > 0) {
                    boolean step = stepsUp(x, y, z, dx, dz);
                    add(out, nx, y + 1, nz, 1 + over + c[2] + c[3] + (step ? s.blocks(TravelClock.STEP) : jumpCost(1)),
                            step ? PathNode.Move.STEP : PathNode.Move.ASCEND);
                }
            }
            if (c[0] >= 0 && c[1] >= 0 && c[2] >= 0 && c[0] + c[1] + c[2] > 0 && floor(nx, y - 1, nz)) {
                add(out, nx, y - 1, nz, 1 + c[0] + c[1] + c[2] + fallCost(1), PathNode.Move.DESCEND);
            }
        }

        /** Whether the floor one level up at (x + dx, z + dz) is low enough to walk onto from (x, y, z). */
        private boolean stepsUp(int x, int y, int z, int dx, int dz) {
            return rise(x, y, z, dx, dz, 1) <= s.stepHeight;
        }

        /** Blocks from the floor of (x, y, z) up to the floor {@code h} levels higher at (x + dx, z + dz). */
        private double rise(int x, int y, int z, int dx, int dz, int h) {
            return h + BlockClass.top(snap.get(x + dx, y + h - 1, z + dz), dx, dz) - BlockClass.top(snap.get(x, y - 1, z));
        }

        /**
         * The level walked on at (nx, nz) coming from (x, y, z) beside it: the same, one up where that takes no jump,
         * one down; MIN_VALUE for anything else.
         */
        int level(int x, int y, int z, int nx, int nz) {
            if (walkable(nx, y, nz)) {
                return y;
            }
            if (walkable(nx, y + 1, nz) && passable(x, y + 2, z) && floor(x, y, z)
                    && stepsUp(x, y, z, Integer.signum(nx - x), Integer.signum(nz - z))) {
                return y + 1;
            }
            return body(nx, y, nz) && walkable(nx, y - 1, nz) ? y - 1 : Integer.MIN_VALUE;
        }

        /**
         * With Jump Boost, up onto the edge of a floor that hangs in the air beside (x, y, z): a deck, a bridge, a gallery. As
         * onto a ledge the jump goes straight up first, so what is below the edge does not matter.
         */
        private void deck(int x, int y, int z, int nx, int nz, List<Edge> out) {
            if (!floor(x, y, z) || !passable(x, y + 3, z)) {
                return;
            }
            for (int h = 2; h <= s.maxJump && passable(x, y + h + 2, z); h++) {
                if (walkable(nx, y + h, nz) && !water(nx, y + h, nz)) {
                    if (rise(x, y, z, nx - x, nz - z, h) <= s.jumpRise()) {
                        add(out, nx, y + h, nz, 1 + jumpCost(h), PathNode.Move.ASCEND);
                    }
                    return;
                }
            }
        }

        void neighbours(int x, int y, int z, List<Edge> out) {
            boolean inWater = water(x, y, z);
            boolean headroom = passable(x, y + 2, z);
            for (int[] d : DIRS) {
                int dx = d[0];
                int dz = d[1];
                boolean diag = dx != 0 && dz != 0;
                if (diag && (!s.allowDiagonal || !body(x + dx, y, z) || !body(x, y, z + dz))) {
                    continue;
                }
                int nx = x + dx;
                int nz = z + dz;
                double step = diag ? 1.41421356 : 1.0;

                boolean jumps = !diag && s.maxJump > 1 && headroom && !inWater;
                if (walkable(nx, y, nz)) {
                    add(out, nx, y, nz, step, diag ? PathNode.Move.DIAGONAL : PathNode.Move.WALK);
                    if (jumps) {
                        deck(x, y, z, nx, nz, out);
                    }
                    continue;
                }
                if (!diag && s.dig != null && !inWater) {
                    digs(x, y, z, dx, dz, out);
                }
                // A low rise (slab, stair from its low side) is stepped up without a jump. The body rises
                // while still partly over this block: its head needs the room above here too (a ceiling two blocks
                // up pins the player under it, jumping in place).
                if (!diag && !inWater && headroom && walkable(nx, y + 1, nz) && floor(x, y, z)) {
                    if (stepsUp(x, y, z, dx, dz)) {
                        add(out, nx, y + 1, nz, step + s.blocks(TravelClock.STEP), PathNode.Move.STEP);
                        continue;
                    }
                }
                // Up onto a ledge (one block, or more with Jump Boost): needs room above the current node for the
                // whole rise; the lowest reachable ledge wins.
                if (!diag && headroom) {
                    boolean up = false;
                    for (int h = 1; h <= s.maxJump && !up; h++) {
                        // A Jump Boost climb needs the arc over the take-off clear to a block above the ledge's
                        // head room: with a ceiling at y+h+2 the jump tops out 0.2 above the ledge and the player
                        // drops back every time (2 up under a log, re-planned again and again).
                        if (h > 1 && !(passable(x, y + h + 1, z) && passable(x, y + h + 2, z))) {
                            break; // ceiling over the take-off
                        }
                        if (walkable(nx, y + h, nz)) {
                            if (!inWater && floor(x, y, z) && rise(x, y, z, dx, dz, h) > s.jumpRise()) {
                                break; // from a slab the same ledge is half a block higher
                            }
                            add(out, nx, y + h, nz, step + jumpCost(h), PathNode.Move.ASCEND);
                            up = true;
                        } else if (passable(nx, y + h, nz) && passable(nx, y + h + 1, nz)) {
                            break; // open in front at this height without a floor: not a ledge
                        }
                    }
                    if (up) {
                        continue;
                    }
                }
                if (!body(nx, y, nz)) {
                    continue;
                }
                if (jumps) {
                    deck(x, y, z, nx, nz, out);
                }
                // Column is open but has no floor: drop down it...
                for (int fall = 1; fall <= s.maxFall; fall++) {
                    int ty = y - fall;
                    if (!passable(nx, ty, nz)) {
                        break;
                    }
                    if (floor(nx, ty, nz) || water(nx, ty, nz)) {
                        add(out, nx, ty, nz, step + fallCost(fall), PathNode.Move.DESCEND);
                        break;
                    }
                }
                // ...or jump over it if it is a one-block gap.
                if (!diag && s.allowGapJumps && headroom && !inWater && passable(nx, y + 2, nz)) {
                    int lx = x + 2 * dx;
                    int lz = z + 2 * dz;
                    if (walkable(lx, y, lz) && passable(lx, y + 2, lz)) {
                        add(out, lx, y, lz, 2.0 + s.blocks(TravelClock.gap(s)), PathNode.Move.GAP_JUMP);
                    }
                }
            }
            if (inWater) {
                if (body(x, y + 1, z) && (water(x, y + 1, z) || floor(x, y + 1, z))) {
                    add(out, x, y + 1, z, 1.5 * s.scale(), PathNode.Move.SWIM_UP);
                }
                if (water(x, y - 1, z) && passable(x, y - 1, z)) {
                    add(out, x, y - 1, z, 1.5 * s.scale(), PathNode.Move.SWIM_DOWN);
                }
            }
        }
    }
}
