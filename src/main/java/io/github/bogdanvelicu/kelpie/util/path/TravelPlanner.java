package io.github.bogdanvelicu.kelpie.util.path;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;

/**
 * The fastest way there, running and teleporting. The way on foot is planned first ({@link Pathfinder#search}); when
 * Instant Transmission may be used and could save time, a second search mixes both: run to an edge, fly, turn in the
 * air, land, run on. {@link TravelClock} then says which of them takes less time.
 *
 * <p>The mixed search is A* over standing spots and over the blocks in the air that hops end in. Hops are resolved as
 * Hypixel does ({@link Transmission}) and aimed all around at a few pitches, straight on, toward the goal, and at
 * landings proposed along the straight line to the goal: the line proposes, time decides. It never costs more than the
 * way on foot, which bounds it. On a long trip through caves the straight line says little about what is left, so there
 * the search keeps near the line through open air ({@link OpenAir}) and the way on foot, and measures along them.
 *
 * <p>Teleporting has to be clearly better: each hop and each take-off costs a little more here than it takes, so a plan
 * does not go up and down for a tick or two, and a mixed plan replaces the run only if it saves {@link #MIN_SAVING}.
 */
final class TravelPlanner {
    /** What a hop costs beyond its time, ticks: its mana may be wanted later, and Hypixel refuses one now and then. */
    static final double HOP_MARGIN = 1.5;
    /** What going into the air costs beyond its time, ticks. */
    static final double TAKE_OFF_MARGIN = 5;
    /** A plan with flights must save this many ticks, and this share of the run, over running all the way. */
    static final double MIN_SAVING = 6;
    static final double MIN_SHARE = 0.06;
    /** Corners make a run this much longer than its blocks (the search does not count them). */
    static final double RUN_FACTOR = 1.1;
    static final double HEURISTIC_WEIGHT = 1.35;
    /** The same along a guide, which knows the way better than a straight line does. */
    static final double GUIDED_WEIGHT = 1.8;
    /** Searches with other prices and weights at most, within {@link #MAX_NANOS} together. */
    private static final int MAX_ROUNDS = 8;
    static final int MAX_NODES = 60_000;
    static final long MAX_NANOS = 700_000_000L;
    /** Trips longer than this (blocks, straight) are searched along a guide. */
    static final double GUIDED = 56;
    /** Time the search for the line through open air may take. */
    static final long LINE_NANOS = 450_000_000L;
    /** A hop shorter than this is no hop. */
    static final double MIN_HOP = 2;

    private static final int YAWS = 16;
    private static final float[] PITCHES = {-30f, -10f, 5f, 25f};
    private static final float STEEP = -62f;
    /** Looks an Etherwarp is tried along from one spot, and the shortest one worth its mana (blocks). */
    private static final int WARP_YAWS = 24;
    private static final float[] WARP_PITCHES = {-40f, -22f, -9f, 2f, 7f, 14f, 26f, 45f};
    private static final int MIN_WARP = 10;
    /** Landings proposed along the line, and the most of them aimed at from one spot. */
    private static final int PROPOSALS = 60;
    private static final int PROPOSALS_AIMED = 6;

    private TravelPlanner() {
    }

    static PathResult plan(BlockSnapshot snap, BlockPos start, Goal goal, PathSettings s, BooleanSupplier cancelled, long t0) {
        PathSettings foot = s.copy().flight(0, 0).warp(0, 0);
        PathResult run = Pathfinder.search(snap, start, goal, foot, cancelled, t0);
        Pathfinder.Grid grid = new Pathfinder.Grid(snap, s);
        if (s.flightRange <= 0 && s.warpRange <= 0 || run.status() == PathResult.Status.CANCELLED) {
            return timed(grid, run);
        }
        return faster(grid, start, goal, run, cancelled, t0);
    }

    /** {@code r} with how long it takes filled in. */
    static PathResult timed(Pathfinder.Grid g, PathResult r) {
        if (!r.usable()) {
            return r;
        }
        TravelClock.Time t = TravelClock.time(g, r.nodes());
        return new PathResult(r.status(), r.nodes(), r.explored(), r.millis(), r.reason(), t.ticks(), t.run(), t.hops());
    }

    /** What a hop costs, in ticks, when a plan needs more mana than there is: the time its mana takes to come back. */
    static double manaPrice(PathSettings s) {
        return s.manaPerTick <= 0 ? 40 : Math.min(40, s.flightMana / s.manaPerTick);
    }

    /** Whether {@code r} saves enough over {@code than} to teleport for (or gets there and {@code than} does not). */
    static boolean clearlyFaster(Pathfinder.Grid g, PathResult r, PathResult than) {
        if (!affordable(g.s, r.nodes())) {
            return false;
        }
        if (than.status() != PathResult.Status.FOUND) {
            return true;
        }
        double t = TravelClock.time(g, than.nodes()).ticks() + TravelClock.turningBack(than.nodes());
        return TravelClock.time(g, r.nodes()).ticks() + TravelClock.turningBack(r.nodes()) < t - Math.max(MIN_SAVING, MIN_SHARE * t);
    }

    /** {@code run} (on foot, or any other plan), or a mixed way that is clearly faster. */
    static PathResult faster(Pathfinder.Grid g, BlockPos start, Goal goal, PathResult run, BooleanSupplier cancelled, long t0) {
        boolean gets = run.status() == PathResult.Status.FOUND;
        if (gets && run.nodes().size() < 2) {
            return run;
        }
        double ticks = gets ? TravelClock.time(g, run.nodes()).ticks() + TravelClock.turningBack(run.nodes()) : Double.MAX_VALUE;
        if (gets && !worthLooking(g.s, start, run, ticks)) {
            return timed(g, run);
        }
        PathResult best = run;
        double bestTicks = ticks;
        double full = manaPrice(g.s);
        // Too far for the mana even in a straight line: with hops free of charge the search would try them all over the place.
        double price = tooFar(g.s, start, goal) ? full / 2 : 0;
        double bestPrice = 0;
        int explored = run.explored();
        Guide guide = guide(g, start, goal, run, cancelled);
        // A quick search first: it always gets there on a long trip. Then a careful one with the time left, bounded by it.
        long deadline = Math.min(System.nanoTime() + MAX_NANOS, Math.max(t0 + g.s.timeoutMs * 1_000_000L, System.nanoTime() + MAX_NANOS / 3));
        double weight = guide == null ? HEURISTIC_WEIGHT : GUIDED_WEIGHT;
        boolean waits = false;
        for (int round = 0; round < MAX_ROUNDS && (round == 0 || System.nanoTime() < deadline); round++) {
            Mixed m = new Mixed(g, start, goal, guide, price, bestTicks, weight, waits, cancelled);
            PathResult r = m.search(t0, deadline);
            explored += m.explored;
            if (r.status() == PathResult.Status.CANCELLED) {
                return r;
            }
            if (r.status() == PathResult.Status.FOUND) {
                TravelClock.Time t = TravelClock.time(g, r.nodes());
                double takes = t.ticks() + TravelClock.turningBack(r.nodes());
                if (t.hops() > 0 && affordable(g.s, r.nodes()) && (best == run && !gets
                        || takes < (best == run ? ticks - Math.max(MIN_SAVING, MIN_SHARE * ticks) : bestTicks))) {
                    best = r;
                    bestTicks = takes;
                    bestPrice = price;
                }
            } else if (r.usable() && !gets && best == run && nearer(goal, r, run)) {
                best = r;
            }
            if (m.shortOfMana && price == 0 && !waits && best.status() == PathResult.Status.FOUND) {
                // The mana ran out on the way: with a price on every hop it is kept for where it saves most. Half of the
                // time it takes to come back at first, then less.
                price = full / 2;
            } else if (price > full / 8) {
                price /= 2;
            } else if (weight > HEURISTIC_WEIGHT) {
                weight = HEURISTIC_WEIGHT;
                price = bestPrice > full / 8 ? 0 : bestPrice;
            } else if (m.shortOfMana && !waits && best.status() != PathResult.Status.FOUND) {
                waits = true; // no way without stopping for mana
                price = 0;
            } else {
                break;
            }
        }
        return timed(g, new PathResult(best.status(), best.nodes(), explored, Pathfinder.ms(t0), best.reason()));
    }

    /** The ways worth following on a long trip: the line through open air and the plan there is; null on a short one. */
    private static Guide guide(Pathfinder.Grid g, BlockPos start, Goal goal, PathResult run, BooleanSupplier cancelled) {
        BlockPos to = goal.hint();
        if (to == null || start.distSqr(to) < GUIDED * GUIDED) {
            return null;
        }
        Guide guide = new Guide();
        List<int[]> line = OpenAir.route(g.snap::get, new int[] {start.getX(), start.getY(), start.getZ()},
                new int[] {to.getX(), to.getY(), to.getZ()}, LINE_NANOS, cancelled);
        if (line != null && to.distSqr(new BlockPos(line.getLast()[0], line.getLast()[1], line.getLast()[2])) <= 64) {
            guide.add(line);
        }
        if (run.status() == PathResult.Status.FOUND) {
            List<int[]> way = new ArrayList<>();
            for (PathNode n : run.nodes()) {
                for (PathNode.Hop h : n.via()) {
                    way.add(new int[] {h.x(), h.y(), h.z()});
                }
                way.add(new int[] {n.x(), n.y(), n.z()});
            }
            guide.add(way);
        }
        return guide.isEmpty() ? null : guide;
    }

    /** How far it still is to the goal along the nearest of some ways there, for the places near them. */
    private static final class Guide {
        /** Places further than this from every way are left out (in cells of 4 blocks). */
        private static final int REACH = 3;
        private final Long2FloatOpenHashMap left = new Long2FloatOpenHashMap();

        Guide() {
            left.defaultReturnValue(Float.NaN);
        }

        boolean isEmpty() {
            return left.isEmpty();
        }

        void add(List<int[]> way) {
            float togo = 0;
            for (int i = way.size() - 1; i >= 0; i--) {
                int[] a = way.get(i);
                int[] b = i == 0 ? a : way.get(i - 1);
                double len = Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
                int steps = Math.max(1, (int) Math.ceil(len / 4));
                for (int k = 0; k < steps; k++) {
                    double f = (double) k / steps;
                    near(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f, (float) (togo + len * f));
                }
                togo += (float) len;
            }
        }

        private void near(double x, double y, double z, float togo) {
            int cx = (int) Math.floor(x) >> 2;
            int cy = (int) Math.floor(y) >> 2;
            int cz = (int) Math.floor(z) >> 2;
            for (int dx = -REACH; dx <= REACH; dx++) {
                for (int dy = -REACH; dy <= REACH; dy++) {
                    for (int dz = -REACH; dz <= REACH; dz++) {
                        long k = BlockPos.asLong(cx + dx, cy + dy, cz + dz);
                        float v = togo + 4 * (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                        float old = left.get(k);
                        if (Float.isNaN(old) || v < old) {
                            left.put(k, v);
                        }
                    }
                }
            }
        }

        /** Blocks to go, or NaN far from every way. */
        float at(int x, int y, int z) {
            return left.get(BlockPos.asLong(x >> 2, y >> 2, z >> 2));
        }
    }

    /** Whether even a straight flight could beat the run. */
    private static boolean worthLooking(PathSettings s, BlockPos start, PathResult run, double ticks) {
        PathNode end = run.last();
        double line = Math.sqrt(start.distToCenterSqr(end.x() + 0.5, end.y() + 0.5, end.z() + 0.5));
        double flight = TravelClock.TAKE_OFF + TravelClock.LANDING + Math.max(1, line / (s.flightRange + 0.7)) * s.hopTicks;
        if (s.warpRange > 0) {
            flight = Math.min(flight, (TravelClock.WARP_AIM + s.hopTicks + TravelClock.LANDING) * Math.max(1, line / s.warpRange));
        }
        return ticks - flight > Math.max(MIN_SAVING, MIN_SHARE * ticks);
    }

    /** Whether the mana there is, and what comes back on the way, is too little for a straight flight to the goal. */
    private static boolean tooFar(PathSettings s, BlockPos start, Goal goal) {
        if (goal.hint() == null) {
            return false;
        }
        double hops = Math.sqrt(start.distSqr(goal.hint())) / (s.flightRange + 0.7);
        return hops * (s.flightMana - s.manaPerTick * s.hopTicks) > s.manaSpare;
    }

    /** The most hops of one flight the mana lasts for, full at the start: too little of it comes back in the air. */
    private static int mostHops(PathSettings s) {
        double each = s.flightMana - s.manaPerTick * s.hopTicks;
        return each <= 0 ? Integer.MAX_VALUE : (int) Math.min(Integer.MAX_VALUE, s.manaMost / each);
    }

    private static boolean affordable(PathSettings s, List<PathNode> path) {
        int most = mostHops(s);
        for (PathNode n : path) {
            if (n.move() == PathNode.Move.FLIGHT && n.hops() > most || n.move() == PathNode.Move.WARP && s.warpMana > s.manaMost) {
                return false;
            }
        }
        return true;
    }

    private static boolean nearer(Goal goal, PathResult a, PathResult b) {
        PathNode p = a.last();
        PathNode q = b.last();
        return q == null || goal.heuristic(p.x(), p.y(), p.z()) < goal.heuristic(q.x(), q.y(), q.z()) - 4;
    }

    private static final class Node {
        final int x;
        final int y;
        final int z;
        final boolean air;
        double g = Double.MAX_VALUE;
        double h;
        Node parent;
        PathNode.Move move = PathNode.Move.START;
        /** The look of the hop that led here. */
        float yaw;
        float pitch;
        /** Hops since the ground. */
        int hops;
        double mana;
        boolean closed;

        Node(int x, int y, int z, boolean air) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.air = air;
        }
    }

    private record Open(Node node, double f, double g) {
    }

    /** One mixed search. Costs are blocks run, as everywhere. */
    private static final class Mixed {
        final Pathfinder.Grid grid;
        final PathSettings s;
        final Goal goal;
        final BlockPos start;
        final BlockPos hint;
        final Guide guide;
        final BooleanSupplier cancelled;
        final double hopCost;
        final double warpCost;
        final double runFactor;
        /** The least a block of the way can cost, for the estimate of what is left. */
        final double perBlock;
        final double bound;
        final double weight;
        final int mostHops;
        /** Whether a plan may stop and wait for mana; else it teleports only with what it has by then. */
        final boolean waits;
        /** Whether a hop was left out for want of mana. */
        boolean shortOfMana;
        final Long2ObjectOpenHashMap<Node> ground = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<Node> air = new Long2ObjectOpenHashMap<>();
        /** Places hops were already tried from: one spot in a few blocks is enough. */
        final LongOpenHashSet launched = new LongOpenHashSet();
        final LongOpenHashSet flown = new LongOpenHashSet();
        final PriorityQueue<Open> open = new PriorityQueue<>((a, b) -> {
            int c = Double.compare(a.f, b.f);
            return c != 0 ? c : Double.compare(b.g, a.g);
        });
        final List<int[]> proposals;
        int explored;

        Mixed(Pathfinder.Grid grid, BlockPos start, Goal goal, Guide guide, double manaPrice, double boundTicks, double weight, boolean waits, BooleanSupplier cancelled) {
            this.grid = grid;
            this.s = grid.s;
            this.goal = goal;
            this.start = start;
            this.hint = goal.hint() == null ? start : goal.hint();
            this.guide = guide;
            this.cancelled = cancelled;
            hopCost = s.blocks(s.hopTicks + HOP_MARGIN + manaPrice);
            warpCost = s.blocks(TravelClock.WARP_AIM + s.hopTicks + TravelClock.LANDING + HOP_MARGIN + TAKE_OFF_MARGIN
                    + (s.flightMana <= 0 ? 0 : manaPrice * s.warpMana / s.flightMana));
            runFactor = RUN_FACTOR * s.runAllowance;
            perBlock = Math.min(runFactor, hopCost / (s.flightRange + 0.7));
            // The hops there is mana for cost nothing in time, so a plan as fast as the bound may cost that much more here.
            double free = manaPrice <= 0 || s.flightMana <= 0 ? 0 : manaPrice * s.manaMost / s.flightMana;
            bound = boundTicks == Double.MAX_VALUE ? Double.MAX_VALUE : s.blocks(boundTicks + free);
            mostHops = mostHops(s);
            this.weight = weight;
            this.waits = waits;
            proposals = propose();
        }

        /** Floors along the straight line to the goal, a few blocks to its sides too: where a flight could land. */
        private List<int[]> propose() {
            List<int[]> out = new ArrayList<>();
            double dx = hint.getX() - start.getX();
            double dy = hint.getY() - start.getY();
            double dz = hint.getZ() - start.getZ();
            double len = Math.hypot(dx, dz);
            if (len < 1) {
                return out;
            }
            double step = Math.max(4, len * 3 / PROPOSALS);
            for (double t = step; t < len + 1; t += step) {
                for (int side = -6; side <= 6; side += 6) {
                    int x = (int) Math.floor(start.getX() + 0.5 + (dx * t - dz * side) / len);
                    int z = (int) Math.floor(start.getZ() + 0.5 + (dz * t + dx * side) / len);
                    int y = (int) Math.round(start.getY() + dy * t / len);
                    for (int d = 0; d <= 12; d++) {
                        int up = d % 2 == 0 ? y + d / 2 : y - (d + 1) / 2;
                        if (grid.walkable(x, up, z) && !grid.water(x, up, z)) {
                            out.add(new int[] {x, up, z});
                            break;
                        }
                    }
                }
            }
            return out;
        }

        PathResult search(long t0, long deadline) {
            Node first = node(start.getX(), start.getY(), start.getZ(), false);
            first.g = 0;
            first.mana = s.manaSpare;
            open.add(new Open(first, first.h * weight, 0));
            Node best = first;
            List<Pathfinder.Edge> edges = new ArrayList<>(16);
            String limit = "goal unreachable in the loaded area";
            while (!open.isEmpty()) {
                Open o = open.poll();
                Node n = o.node;
                if (n.closed || o.g > n.g) {
                    continue;
                }
                n.closed = true;
                if (!n.air && goal.isEnd(n.x, n.y, n.z)) {
                    return new PathResult(PathResult.Status.FOUND, Pathfinder.straighten(grid, build(n)), explored, Pathfinder.ms(t0), "");
                }
                if (!n.air && n.h < best.h) {
                    best = n;
                }
                if (++explored >= Math.min(MAX_NODES, s.maxNodes)) {
                    limit = "node limit";
                    break;
                }
                if ((explored & 127) == 0) {
                    if (cancelled.getAsBoolean()) {
                        return new PathResult(PathResult.Status.CANCELLED, List.of(), explored, Pathfinder.ms(t0), "cancelled");
                    }
                    if (System.nanoTime() > deadline) {
                        limit = "time limit";
                        break;
                    }
                }
                if (n.air) {
                    land(n);
                    if (n.hops < mostHops && hasMana(n) && (flown.add(BlockPos.asLong(n.x >> 1, n.y >> 1, n.z >> 1)) || near(n))) {
                        hops(n);
                    }
                    continue;
                }
                edges.clear();
                grid.neighbours(n.x, n.y, n.z, edges);
                for (Pathfinder.Edge e : edges) {
                    double back = n.move == PathNode.Move.FLIGHT || n.move == PathNode.Move.WARP ? turnBack(n, e.x() - n.x, e.z() - n.z) : 0;
                    reach(node(e.x(), e.y(), e.z(), false), n, n.g + e.cost() * runFactor + back, e.move(), 0, 0);
                }
                if (!grid.floor(n.x, n.y, n.z) || grid.water(n.x, n.y, n.z)) {
                    continue;
                }
                boolean fly = s.flightRange > 0 && hasMana(n);
                boolean warp = s.warpRange > 0 && s.warpMana <= s.manaMost && (waits || n.mana >= s.warpMana);
                if ((fly || warp) && launched.add(BlockPos.asLong(Math.floorDiv(n.x, 3), n.y >> 1, Math.floorDiv(n.z, 3)))) {
                    if (fly) {
                        hops(n);
                    }
                    if (warp) {
                        warps(n);
                    }
                }
            }
            if (s.allowPartial && best != first) {
                return new PathResult(PathResult.Status.PARTIAL, build(best), explored, Pathfinder.ms(t0), limit);
            }
            return PathResult.failed(limit, explored, Pathfinder.ms(t0));
        }

        private boolean hasMana(Node n) {
            boolean has = waits || n.mana >= s.flightMana;
            shortOfMana |= !has;
            return has;
        }

        private boolean near(Node n) {
            return Math.abs(n.x - hint.getX()) <= s.flightRange && Math.abs(n.z - hint.getZ()) <= s.flightRange
                    && Math.abs(n.y - hint.getY()) <= s.flightRange;
        }

        private Node node(int x, int y, int z, boolean inAir) {
            Long2ObjectOpenHashMap<Node> all = inAir ? air : ground;
            long k = BlockPos.asLong(x, y, z);
            Node n = all.get(k);
            if (n == null) {
                n = new Node(x, y, z, inAir);
                float along = guide == null ? 0 : guide.at(x, y, z);
                n.h = Float.isNaN(along) ? Double.POSITIVE_INFINITY : Math.max(along, goal.heuristic(x, y, z)) * perBlock;
                all.put(k, n);
            }
            return n;
        }

        private void reach(Node m, Node from, double g, PathNode.Move move, float yaw, float pitch) {
            if (m.closed || g >= m.g || g + m.h * 0.8 > bound || m.h == Double.POSITIVE_INFINITY) {
                return;
            }
            m.g = g;
            m.parent = from;
            m.move = move;
            m.yaw = yaw;
            m.pitch = pitch;
            m.hops = m.air ? from.hops + 1 : 0;
            // What comes back meanwhile; the margins and prices in the costs are no time.
            double ticks = m.air ? s.hopTicks : (g - from.g) / s.runSpeed / (from.air ? 1 : runFactor);
            m.mana = Math.min(s.manaMost, from.mana + ticks * s.manaPerTick)
                    - (m.air ? s.flightMana : move == PathNode.Move.WARP ? s.warpMana : 0);
            open.add(new Open(m, g + m.h * weight, g));
        }

        /** Falling from where a hop ended onto the floor below. */
        private void land(Node n) {
            int y = grid.landing(n.x, n.y, n.z);
            if (y == Integer.MIN_VALUE || grid.water(n.x, y, n.z)) {
                return;
            }
            double fall = s.blocks(PathSettings.fallTicks(n.y - y) + TravelClock.LANDING);
            // The narrower the spot, the likelier a landing a block off misses it.
            double narrow = s.wallPenalty <= 0 ? 0 : s.blocks(5) * grid.closeness(n.x, y, n.z) / s.wallPenalty;
            reach(node(n.x, y, n.z, false), n, n.g + fall + narrow + grid.penalty(n.x, y, n.z), PathNode.Move.FLIGHT, n.yaw, n.pitch);
        }

        private void hops(Node n) {
            double x = n.x + 0.5;
            double z = n.z + 0.5;
            double y = n.air ? n.y : n.y - 1 + BlockClass.top(grid.snap.get(n.x, n.y - 1, n.z));
            double[] came = n.air ? Transmission.dir(n.yaw, n.pitch) : null;
            for (int i = 0; i < YAWS; i++) {
                float yaw = i * 360f / YAWS;
                for (float pitch : PITCHES) {
                    hop(n, x, y, z, came, yaw, pitch);
                }
                if ((i & 1) == 0) { // out of a pit too, whatever the goal's height: at a flat pitch it is climbed to and fro
                    hop(n, x, y, z, came, yaw, STEEP);
                }
            }
            if (n.air) {
                hop(n, x, y, z, came, n.yaw, n.pitch);
            }
            // Toward the goal: straight, and over its floor at full range when it is nearer than that.
            double tx = hint.getX() + 0.5 - x;
            double tz = hint.getZ() + 0.5 - z;
            double flat = Math.hypot(tx, tz);
            if (flat > 1) {
                float yaw = (float) Math.toDegrees(Math.atan2(-tx, tz));
                hop(n, x, y, z, came, yaw, pitch(flat, hint.getY() + 1 - y));
                if (flat <= s.flightRange) {
                    hop(n, x, y, z, came, yaw, (float) -Math.toDegrees(Math.acos(flat / s.flightRange)));
                } else {
                    for (float pitch : PITCHES) {
                        hop(n, x, y, z, came, yaw, pitch);
                    }
                }
            }
            int aimed = 0;
            for (int i = proposals.size() - 1; i >= 0 && aimed < PROPOSALS_AIMED; i--) {
                int[] p = proposals.get(i);
                double px = p[0] + 0.5 - x;
                double pz = p[2] + 0.5 - z;
                double d = Math.hypot(px, pz);
                if (d < s.flightRange * 0.6 || d > s.flightRange * 3 + 1) {
                    continue;
                }
                aimed++;
                hop(n, x, y, z, came, (float) Math.toDegrees(Math.atan2(-px, pz)), pitch(d, p[1] + 1 - y));
            }
        }

        /** Etherwarps from {@code n}: onto what is seen all around, along the line to the goal, and at the goal. */
        private void warps(Node n) {
            Vec3 eye = new Vec3(n.x + 0.5, n.y - 1 + BlockClass.top(grid.snap.get(n.x, n.y - 1, n.z)) + WarpEye.height(), n.z + 0.5);
            LongOpenHashSet tried = new LongOpenHashSet();
            warp(n, eye, hint.getX(), hint.getY(), hint.getZ(), tried);
            for (int[] p : proposals) {
                warp(n, eye, p[0], p[1], p[2], tried);
            }
            float ahead = (float) Math.toDegrees(Math.atan2(n.x - hint.getX(), hint.getZ() - n.z));
            for (int i = 0; i < WARP_YAWS; i++) {
                for (float pitch : WARP_PITCHES) {
                    double[] d = Transmission.dir(ahead + i * 360f / WARP_YAWS, pitch);
                    int[] hit = TeleportPlanner.firstSolid(grid::flags, eye, eye.add(d[0] * s.warpRange, d[1] * s.warpRange, d[2] * s.warpRange));
                    if (hit != null) {
                        warp(n, eye, hit[0], hit[1] + 1, hit[2], tried);
                    }
                }
            }
        }

        private void warp(Node n, Vec3 eye, int x, int y, int z, LongOpenHashSet tried) {
            long k = BlockPos.asLong(x, y, z);
            if (!tried.add(k) || s.noWarp.contains(k) || Math.abs(x - n.x) + Math.abs(y - n.y) + Math.abs(z - n.z) < MIN_WARP
                    || !grid.walkable(x, y, z) || grid.water(x, y, z)) {
                return;
            }
            Node m = node(x, y, z, false);
            // As on landing from a flight: a narrow spot is a hard one to aim at.
            double narrow = s.wallPenalty <= 0 ? 0 : s.blocks(5) * grid.closeness(x, y, z) / s.wallPenalty;
            double cost = n.g + warpCost + narrow + grid.penalty(x, y, z) + turnBack(n, x - n.x, z - n.z);
            if (m.closed || cost >= m.g || cost + m.h * 0.8 > bound) {
                return;
            }
            Vec3 aim = TeleportPlanner.etherAim(grid::flags, eye, x, y, z, s.warpRange);
            if (aim == null) {
                return;
            }
            Vec3 d = aim.subtract(eye);
            float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            reach(m, n, cost, PathNode.Move.WARP, yaw, (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
        }

        /** What going on along (dx, dz) from {@code n} costs for turning back, in blocks. */
        private double turnBack(Node n, double dx, double dz) {
            if (n.air || n.move == PathNode.Move.FLIGHT || n.move == PathNode.Move.WARP) {
                double[] came = Transmission.dir(n.yaw, 0);
                return s.blocks(TravelClock.turnBack(came[0], came[2], dx, dz));
            }
            return n.parent == null ? 0 : s.blocks(TravelClock.turnBack(n.x - n.parent.x, n.z - n.parent.z, dx, dz));
        }

        private static float pitch(double flat, double up) {
            return (float) Math.clamp(-Math.toDegrees(Math.atan2(up, flat)), -85, 60);
        }

        private void hop(Node n, double x, double y, double z, double[] came, float yaw, float pitch) {
            double[] d = Transmission.dir(yaw, pitch);
            double turn = came == null ? 0 : TravelClock.angle(came, d);
            if (turn > 120) {
                return; // back where it came from
            }
            if (n.air) {
                y -= TravelClock.fallen(grid.free, n.x, n.y, n.z, turn, 0); // while the camera turns
            }
            int[] l = Transmission.hop(grid.free, x, y, z, d, s.flightRange);
            double moved = Transmission.travel(x, y, z, l);
            if (moved < MIN_HOP) {
                return;
            }
            double cost = n.g + hopCost + s.blocks(came == null ? TravelClock.TAKE_OFF + TAKE_OFF_MARGIN : TravelClock.bend(turn)) + turnBack(n, d[0], d[2]);
            Node m = node(l[0], l[1], l[2], true);
            if (m.closed || cost >= m.g || cost + m.h * 0.8 > bound
                    || !Transmission.roomy(grid.free, x, y, z, d, moved - 0.5, Transmission.MARGIN)) {
                return; // no better, or through a gap Hypixel may refuse
            }
            reach(m, n, cost, PathNode.Move.HOP, yaw, pitch);
        }

        /** The way to {@code end}, the hops of a flight gathered in the node it lands on. */
        private List<PathNode> build(Node end) {
            List<PathNode> out = new ArrayList<>();
            for (Node n = end; n != null; n = n.parent) {
                if (n.move == PathNode.Move.WARP) {
                    out.add(new PathNode(n.x, n.y, n.z, n.move, n.yaw, n.pitch, 1,
                            List.of(new PathNode.Hop(n.x, n.y, n.z, n.yaw, n.pitch))));
                    continue;
                }
                if (n.move != PathNode.Move.FLIGHT) {
                    out.add(new PathNode(n.x, n.y, n.z, n.move));
                    continue;
                }
                List<PathNode.Hop> via = new ArrayList<>();
                Node h = n.parent;
                for (; h.air; h = h.parent) {
                    via.add(new PathNode.Hop(h.x, h.y, h.z, h.yaw, h.pitch));
                    if (!h.parent.air) {
                        break;
                    }
                }
                Collections.reverse(via);
                out.add(new PathNode(n.x, n.y, n.z, PathNode.Move.FLIGHT, h.yaw, h.pitch, via.size(), List.copyOf(via)));
                n = h; // the hop from the launch spot: next comes that spot
            }
            Collections.reverse(out);
            return out;
        }
    }
}
