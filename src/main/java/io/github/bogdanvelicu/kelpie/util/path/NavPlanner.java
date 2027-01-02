package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.Kelpie;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.Int2DoubleOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/**
 * Long routes on islands with a {@link NavGraph}: A* over the graph's nodes (walks and checked teleport chains), then
 * the block-level search fills in the short walks between consecutive nodes, so the result is an ordinary path for
 * {@link PathExecutor} (teleports appear as {@link PathNode.Move#FLIGHT} nodes at their landing).
 *
 * <p>The graph is only used when start and goal are both on it; otherwise, or when the goal cannot be tied to a node,
 * the caller's plain search runs instead.
 */
public final class NavPlanner {
    /** Walking reach from the start / to the goal when tying them to graph nodes. */
    static final double START_REACH = 10.0;
    static final double END_REACH = 18.0;
    /** Cost per block still to go, for the A* estimate on foot; flights can make it less. */
    static final double WALK_H = 0.9;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Kelpie nav planner");
        t.setDaemon(true);
        return t;
    });
    private static NavGraph override;
    private static NavGraph mines;
    private static boolean minesTried;

    private NavPlanner() {
    }

    /** The graph for a Hypixel area name, or null. */
    public static synchronized NavGraph forArea(String area) {
        if (override != null) {
            return override;
        }
        if (area == null || !area.contains("Dwarven Mines")) {
            return null;
        }
        if (!minesTried) {
            minesTried = true;
            try (InputStream in = NavPlanner.class.getResourceAsStream("/assets/kelpie/nav/dwarven_mines.nav")) {
                mines = in == null ? null : NavGraph.read(in);
            } catch (Exception e) {
                Kelpie.LOGGER.warn("Dwarven Mines navigation graph unavailable: {}", e.toString());
            }
        }
        return mines;
    }

    /** Tests: use {@code g} everywhere (null restores the shipped graphs). */
    public static synchronized void overrideForTest(NavGraph g) {
        override = g;
    }

    /**
     * Plans on {@code g} in the background, or returns null when the graph does not cover the start and the goal.
     * Client thread (it snapshots the blocks first).
     */
    public static CompletableFuture<PathResult> planAsync(NavGraph g, BlockPos start, Goal goal, PathSettings settings) {
        BlockPos hint = goal.hint();
        if (g == null || start == null || hint == null || !g.covers(start.getX(), start.getZ())
                || !g.covers(hint.getX(), hint.getZ())) {
            return null;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return null;
        }
        long t0 = System.nanoTime();
        PathSettings s = settings.copy();
        int m = 48;
        BlockSnapshot snap = BlockSnapshot.capture(level,
                Math.min(start.getX(), hint.getX()) - m, Math.min(start.getY(), hint.getY()) - 64, Math.min(start.getZ(), hint.getZ()) - m,
                Math.max(start.getX(), hint.getX()) + m, Math.max(start.getY(), hint.getY()) + 64, Math.max(start.getZ(), hint.getZ()) + m, s.memory);
        Goal fixed = goal.forSearch();
        CompletableFuture<PathResult> future = new CompletableFuture<>();
        EXECUTOR.execute(() -> {
            PathResult r;
            try {
                r = plan(g, snap, start, fixed, s, future::isCancelled, t0);
            } catch (Throwable t) {
                Kelpie.LOGGER.error("Navigation graph planning failed", t);
                r = PathResult.failed("error: " + t, 0, (System.nanoTime() - t0) / 1_000_000);
            }
            future.complete(r);
        });
        return future;
    }

    /**
     * Plans on the calling thread over an existing snapshot: the way on foot, the way with the graph's teleports, and
     * {@link TravelPlanner}'s own search between them; the fastest by {@link TravelClock} wins.
     */
    static PathResult plan(NavGraph g, BlockSnapshot snap, BlockPos start, Goal goal, PathSettings s,
                           BooleanSupplier cancelled, long t0) {
        PathSettings walk = s.copy();
        walk.flight(0, 0).warp(0, 0);
        walk.allowPartial = false;
        // The graph's edges are priced by length alone, so the ways onto and off it are too.
        Pathfinder.Grid grid = new Pathfinder.Grid(snap, walk.copy().wallPenalty(0));
        Ends ends = tie(g, grid, start, goal);
        if (ends == null) {
            return TravelPlanner.plan(snap, start, goal, s, cancelled, t0); // close by, or off the graph: plain search
        }
        PathResult best = route(g, snap, start, goal, s, walk, ends, false, 0, cancelled, t0);
        Pathfinder.Grid full = new Pathfinder.Grid(snap, s);
        if (s.flightRange > 0 && best.status() != PathResult.Status.CANCELLED) {
            if (Math.abs(s.flightRange - g.range) < 0.5) {
                best = withTeleports(g, full, start, goal, walk, ends, best, cancelled, t0);
            }
            if (best.status() != PathResult.Status.CANCELLED) {
                return TravelPlanner.faster(full, start, goal, best, cancelled, t0);
            }
        }
        return TravelPlanner.timed(full, best);
    }

    /** {@code run}, or the graph's way with teleports when that is clearly faster. */
    private static PathResult withTeleports(NavGraph g, Pathfinder.Grid full, BlockPos start, Goal goal, PathSettings walk,
                                            Ends ends, PathResult run, BooleanSupplier cancelled, long t0) {
        PathResult best = run;
        double price = 0;
        for (int round = 0; round < 2; round++) {
            PathResult r = route(g, full.snap, start, goal, full.s, walk, ends, true, price, cancelled, t0);
            if (r.status() == PathResult.Status.CANCELLED) {
                return r;
            }
            if (r.status() != PathResult.Status.FOUND) {
                break;
            }
            best = TravelPlanner.clearlyFaster(full, r, best) ? r : best;
            if (TravelClock.time(full, r.nodes()).manaWait() <= 0) {
                break;
            }
            price = TravelPlanner.manaPrice(full.s);
        }
        return best;
    }

    /** The graph nodes the start and the goal can be tied to, with the walk to and from each. */
    private record Ends(Int2DoubleOpenHashMap start, Int2DoubleOpenHashMap goal) {
    }

    /** Null when the goal is close by, or either end is off the graph. */
    private static Ends tie(NavGraph g, Pathfinder.Grid grid, BlockPos start, Goal goal) {
        Int2DoubleOpenHashMap startCost = new Int2DoubleOpenHashMap();
        boolean[] goalNear = {false};
        Pathfinder.flood(grid, start.getX(), start.getY(), start.getZ(), START_REACH, (x, y, z, c) -> {
            if (goal.isEnd(x, y, z)) {
                goalNear[0] = true;
            }
            int n = g.at(x, y, z);
            if (n >= 0 && !startCost.containsKey(n)) {
                startCost.put(n, c);
            }
            return true;
        });
        if (goalNear[0] || startCost.isEmpty()) {
            return null;
        }
        BlockPos hint = goal.hint();
        IntArrayList cand = g.near(hint.getX(), hint.getY(), hint.getZ(), 14, 24);
        Int2DoubleOpenHashMap endCost = new Int2DoubleOpenHashMap();
        cand.sort((a, b) -> Double.compare(dist(g, a, hint), dist(g, b, hint)));
        for (int i = 0; i < Math.min(40, cand.size()); i++) {
            int n = cand.getInt(i);
            double[] best = {-1};
            Pathfinder.flood(grid, g.nx[n], g.ny[n], g.nz[n], END_REACH, (x, y, z, c) -> {
                if (goal.isEnd(x, y, z)) {
                    best[0] = c;
                    return false;
                }
                return true;
            });
            if (best[0] >= 0) {
                endCost.put(n, best[0]);
            }
        }
        return endCost.isEmpty() ? null : new Ends(startCost, endCost);
    }

    /**
     * What teleport edge {@code e} from node {@code i} costs this player: hops, take-off and landing at their times, the
     * fall, and the walk on to the node.
     */
    static double teleportCost(NavGraph g, int i, int e, PathSettings s, double manaPrice) {
        BlockPos land = BlockPos.of(g.land[e]);
        double top = g.ny[i] - Math.sin(Math.toRadians(g.pitch[e])) * g.range * g.hops[e];
        int fall = PathSettings.fallTicks(Math.max(0, top - land.getY()));
        double walkOn = Math.max(0, g.cost[e] - g.hops[e] * NavGraph.HOP_COST - NavGraph.LAND_COST
                - fall * PathSettings.BLOCKS_PER_TICK);
        return walkOn + s.blocks(g.hops[e] * (s.hopTicks + TravelPlanner.HOP_MARGIN + manaPrice) + TravelClock.TAKE_OFF
                + TravelPlanner.TAKE_OFF_MARGIN + TravelClock.LANDING + fall);
    }

    /**
     * What walk edge {@code e} from node {@code i} costs this player. The graph is priced at vanilla speed; what an edge up
     * or down costs beyond its length is jumps and falls, which take as long however fast one runs.
     */
    static double walkCost(NavGraph g, int i, int e, PathSettings s) {
        int j = g.to[e];
        if (g.ny[j] == g.ny[i]) {
            return g.cost[e];
        }
        double flat = Math.hypot(g.nx[j] - g.nx[i], g.nz[j] - g.nz[i]);
        return g.cost[e] + Math.max(0, g.cost[e] - flat) * Math.max(0, s.scale() - 1);
    }

    private static PathResult route(NavGraph g, BlockSnapshot snap, BlockPos start, Goal goal, PathSettings s,
                                    PathSettings walk, Ends ends, boolean teleports, double manaPrice,
                                    BooleanSupplier cancelled, long t0) {
        BlockPos hint = goal.hint();
        Int2DoubleOpenHashMap startCost = ends.start();
        Int2DoubleOpenHashMap endCost = ends.goal();
        // A* over the graph; node index n stands for the goal.
        int n = g.nodeCount();
        double[] gs = new double[n + 1];
        int[] parent = new int[n + 1];
        int[] via = new int[n + 1];
        Arrays.fill(gs, Double.MAX_VALUE);
        Arrays.fill(parent, -2);
        Arrays.fill(via, -1); // start nodes are reached by walking from the start, not by an edge
        double hf = teleports ? Math.min(WALK_H, s.blocks(s.hopTicks + TravelPlanner.HOP_MARGIN + manaPrice) / (g.range + 0.7)) : WALK_H;
        PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[1], b[1]));
        for (var en : startCost.int2DoubleEntrySet()) {
            int i = en.getIntKey();
            gs[i] = en.getDoubleValue();
            parent[i] = -1;
            open.add(new double[] {i, gs[i] + hf * dist(g, i, hint), gs[i]});
        }
        int explored = 0;
        boolean found = false;
        while (!open.isEmpty()) {
            if (cancelled.getAsBoolean()) {
                return new PathResult(PathResult.Status.CANCELLED, List.of(), explored, ms(t0), "cancelled");
            }
            double[] o = open.poll();
            int i = (int) o[0];
            if (o[2] > gs[i]) {
                continue;
            }
            if (i == n) {
                found = true;
                break;
            }
            explored++;
            if (endCost.containsKey(i)) {
                double c = gs[i] + endCost.get(i);
                if (c < gs[n]) {
                    gs[n] = c;
                    parent[n] = i;
                    via[n] = -1;
                    open.add(new double[] {n, c, c});
                }
            }
            for (int e = g.first[i]; e < g.first[i + 1]; e++) {
                boolean tp = g.type[e] == NavGraph.TELEPORT;
                if (tp && !teleports) {
                    continue;
                }
                int j = g.to[e];
                double c = gs[i] + (tp ? teleportCost(g, i, e, s, manaPrice) : walkCost(g, i, e, s));
                if (c < gs[j]) {
                    gs[j] = c;
                    parent[j] = i;
                    via[j] = e;
                    open.add(new double[] {j, c + hf * dist(g, j, hint), c});
                }
            }
        }
        if (!found) {
            return Pathfinder.search(snap, start, goal, walk, cancelled, t0);
        }

        // Node chain, start to goal: the edge used to reach each node.
        List<int[]> chain = new ArrayList<>(); // {node, edge}
        for (int i = parent[n]; i >= 0; i = parent[i]) {
            chain.add(new int[] {i, via[i]});
            if (parent[i] == -1) {
                break;
            }
        }
        Collections.reverse(chain);

        // Expand: block-level walks between nodes, teleports as FLIGHT nodes at their landing.
        List<PathNode> path = new ArrayList<>();
        path.add(new PathNode(start.getX(), start.getY(), start.getZ(), PathNode.Move.START));
        BlockPos cur = start;
        int walkTo = -1; // pending walk target node
        for (int k = 0; k < chain.size(); k++) {
            int node = chain.get(k)[0];
            int e = chain.get(k)[1];
            if (e >= 0 && g.type[e] == NavGraph.TELEPORT) {
                if (walkTo >= 0 && !walk(snap, walk, cur, Goal.block(pos(g, walkTo)), path, cancelled, t0)) {
                    return partial(path, explored, t0, "walk between graph nodes failed: " + cur.toShortString() + " to " + pos(g, walkTo).toShortString());
                }
                if (walkTo >= 0) {
                    cur = pos(g, walkTo);
                }
                BlockPos land = BlockPos.of(g.land[e]);
                double feet = cur.getY() - 1 + BlockClass.top(snap.get(cur.getX(), cur.getY() - 1, cur.getZ()));
                int[][] landings = Transmission.chain(new Pathfinder.Grid(snap, walk).free, cur.getX() + 0.5, feet, cur.getZ() + 0.5,
                        g.yaw[e], g.pitch[e], g.range, g.hops[e]);
                if (landings.length < g.hops[e]) {
                    return partial(path, explored, t0, "a teleport of the graph is blocked at " + cur.toShortString());
                }
                List<PathNode.Hop> hops = new ArrayList<>();
                for (int[] l : landings) {
                    hops.add(new PathNode.Hop(l[0], l[1], l[2], g.yaw[e], g.pitch[e]));
                }
                path.add(new PathNode(land.getX(), land.getY(), land.getZ(), PathNode.Move.FLIGHT, g.yaw[e], g.pitch[e],
                        g.hops[e], List.copyOf(hops)));
                cur = land;
            }
            walkTo = node;
        }
        if (walkTo >= 0 && !pos(g, walkTo).equals(cur)) {
            if (!walk(snap, walk, cur, Goal.block(pos(g, walkTo)), path, cancelled, t0)) {
                return partial(path, explored, t0, "walk between graph nodes failed: " + cur.toShortString() + " to " + pos(g, walkTo).toShortString());
            }
            cur = pos(g, walkTo);
        }
        if (!walk(snap, walk, cur, goal, path, cancelled, t0)) {
            return partial(path, explored, t0, "walk from the graph to the goal failed");
        }
        return new PathResult(PathResult.Status.FOUND, Pathfinder.straighten(new Pathfinder.Grid(snap, walk), path), explored, ms(t0), "");
    }

    /** How far (blocks) a place may be from the graph's nodes for {@link #route}. */
    static final int ROUTE_REACH = 14;

    /**
     * The nodes to walk by from {@code from} to {@code to}, found on the graph alone, so it needs no blocks: the way to a
     * place that is not loaded yet. It ends at the node nearest to {@code to}. Null when the graph has no such way.
     */
    static List<BlockPos> route(NavGraph g, BlockPos from, BlockPos to) {
        if (g == null) {
            return null;
        }
        IntArrayList starts = g.near(from.getX(), from.getY(), from.getZ(), (int) START_REACH, 3);
        int end = nearest(g, g.near(to.getX(), to.getY(), to.getZ(), ROUTE_REACH, 6), to);
        if (starts.isEmpty() || end < 0) {
            return null;
        }
        double[] cost = new double[g.nodeCount()];
        int[] parent = new int[g.nodeCount()];
        Arrays.fill(cost, Double.MAX_VALUE);
        Arrays.fill(parent, -1);
        PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[1], b[1]));
        for (int i : starts) {
            cost[i] = 2 * dist(g, i, from); // no blocks to measure with: a detour is likely, so nearer nodes are better
            open.add(new double[] {i, cost[i] + WALK_H * dist(g, i, to), cost[i]});
        }
        while (!open.isEmpty()) {
            double[] o = open.poll();
            int i = (int) o[0];
            if (i == end) {
                List<BlockPos> out = new ArrayList<>();
                for (int n = end; n >= 0; n = parent[n]) {
                    out.add(pos(g, n));
                }
                Collections.reverse(out);
                return out;
            }
            if (o[2] > cost[i]) {
                continue;
            }
            for (int e = g.first[i]; e < g.first[i + 1]; e++) {
                int j = g.to[e];
                double c = cost[i] + g.cost[e];
                if (g.type[e] == NavGraph.WALK && c < cost[j]) {
                    cost[j] = c;
                    parent[j] = i;
                    open.add(new double[] {j, c + WALK_H * dist(g, j, to), c});
                }
            }
        }
        return null;
    }

    private static int nearest(NavGraph g, IntArrayList nodes, BlockPos p) {
        int best = -1;
        for (int n : nodes) {
            if (best < 0 || dist(g, n, p) < dist(g, best, p)) {
                best = n;
            }
        }
        return best;
    }

    /** Appends a block-level walk from {@code from} to {@code goal} (without its first node). */
    private static boolean walk(BlockSnapshot snap, PathSettings walk, BlockPos from, Goal goal, List<PathNode> path,
                                BooleanSupplier cancelled, long t0) {
        if (goal.isEnd(from.getX(), from.getY(), from.getZ())) {
            return true;
        }
        PathResult r = Pathfinder.search(snap, from, goal, walk, cancelled, System.nanoTime());
        if (r.status() != PathResult.Status.FOUND) {
            return false;
        }
        path.addAll(r.nodes().subList(1, r.nodes().size()));
        return true;
    }

    private static PathResult partial(List<PathNode> path, int explored, long t0, String why) {
        return path.size() > 1 ? new PathResult(PathResult.Status.PARTIAL, path, explored, ms(t0), why)
                : PathResult.failed(why, explored, ms(t0));
    }

    private static BlockPos pos(NavGraph g, int i) {
        return new BlockPos(g.nx[i], g.ny[i], g.nz[i]);
    }

    private static double dist(NavGraph g, int i, BlockPos p) {
        double dx = g.nx[i] - p.getX();
        double dy = g.ny[i] - p.getY();
        double dz = g.nz[i] - p.getZ();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static long ms(long t0) {
        return (System.nanoTime() - t0) / 1_000_000;
    }
}
