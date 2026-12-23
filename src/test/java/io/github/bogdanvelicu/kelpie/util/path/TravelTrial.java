package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One trip by each old travel mode and by {@link TravelPlanner}, all timed with one clock: running tick by tick in the
 * movement simulator ({@link SimWalk}), clicks at the recorded pace with the turns between them, falls by physics.
 */
final class TravelTrial {
    /** Ticks of a trip (-1 = did not get there), clicks in it, the search's time, and what is worth noting. */
    record Leg(double ticks, int hops, long searchMs, String note) {
        boolean there() {
            return ticks >= 0;
        }

        @Override
        public String toString() {
            return there() ? String.format(Locale.ROOT, "%4.0f (%2dh)%s", ticks, hops, note.isEmpty() ? "" : "*") : "   -     ";
        }
    }

    final BlockGetter world;
    final BlockSnapshot snap;
    final BlockPos from;
    final BlockPos to;
    final MoveSim.Stats stats;
    final double range;
    final Transmission.Free free;

    TravelTrial(BlockGetter world, BlockSnapshot snap, BlockPos from, BlockPos to, MoveSim.Stats stats, double range) {
        this.world = world;
        this.snap = snap;
        this.from = from;
        this.to = to;
        this.stats = stats;
        this.range = range;
        this.free = Transmission.Free.of(world);
    }

    double speed() {
        return stats.speed() * PathSettings.RUN_PER_SPEED;
    }

    /** The settings the old modes searched with: vanilla speed, whatever the player's. */
    PathSettings old() {
        return new PathSettings().allowWater(false).applyJumpBoost(stats.jumpBoost() - 1).stepHeight(stats.stepHeight()).maxRange(512);
    }

    PathSettings now() {
        return old().runSpeed(speed()).flight((int) range, 22);
    }

    Leg walk() {
        PathResult r = Pathfinder.search(snap, from, goal(), old(), () -> false, System.nanoTime());
        return price(r);
    }

    Goal goal() {
        return Goal.block(to);
    }

    Leg planner(PathSettings s, NavGraph graph) {
        long t0 = System.nanoTime();
        PathResult r = graph == null ? TravelPlanner.plan(snap, from, goal(), s, () -> false, t0)
                : NavPlanner.plan(graph, snap, from, goal(), s, () -> false, t0);
        return price(r);
    }

    /** The ground route with single level teleports along it ("AOTV: Ground Route"). */
    Leg ground() {
        PathResult r = Pathfinder.search(snap, from, goal(), old(), () -> false, System.nanoTime());
        if (r.status() != PathResult.Status.FOUND) {
            return new Leg(-1, 0, r.millis(), r.reason());
        }
        List<PathNode> path = r.nodes();
        List<TeleportPlanner.Hop> hops = TeleportPlanner.plan((x, y, z) -> BlockClass.of(snap.get(x, y, z)), path,
                new TeleportItem(0, (int) range, 22, 0, 0), 6);
        double ticks = 0;
        int at = 0;
        StringBuilder note = new StringBuilder();
        for (TeleportPlanner.Hop h : hops) {
            int i = launch(path, at, h);
            ticks += run(path.subList(at, i + 1), note) + TravelClock.TAKE_OFF + TravelPace.HOP_TICKS + TravelClock.LANDING;
            at = h.index();
        }
        ticks += run(path.subList(at, path.size()), note);
        return new Leg(ticks, hops.size(), r.millis(), note.toString());
    }

    private int launch(List<PathNode> path, int at, TeleportPlanner.Hop h) {
        int best = at;
        double bestOff = Double.MAX_VALUE;
        for (int i = at; i < h.index(); i++) {
            double off = Math.abs(path.get(i).center().distanceTo(Vec3.atBottomCenterOf(h.land())) - range);
            if (off < bestOff) {
                bestOff = off;
                best = i;
            }
        }
        return best;
    }

    /** Clicks along a line through open air, the rest on foot ("AOTV: Direct"). */
    Leg direct() {
        long t0 = System.nanoTime();
        int[] a = {from.getX(), from.getY(), from.getZ()};
        int[] b = {to.getX(), to.getY(), to.getZ()};
        List<int[]> line = OpenAir.route(snap::get, a, b, () -> false);
        if (line == null || Math.sqrt(to.distSqr(new BlockPos(line.getLast()[0], line.getLast()[1], line.getLast()[2]))) > 8) {
            PathResult r = Pathfinder.search(snap, from, goal(), old(), () -> false, System.nanoTime());
            line = r.usable() ? Approach.straightened(snap::get, r.nodes()) : line;
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        if (line == null || line.size() < 3) {
            return walk();
        }
        double[] walked = {0};
        List<double[]> clicks = Approach.simulate(free, line, range, 8, 120, walked, true);
        if (clicks.isEmpty()) {
            return walk();
        }
        double ticks = TravelClock.TAKE_OFF + walked[0] / speed();
        double[] look = null;
        double x = from.getX() + 0.5, y = from.getY(), z = from.getZ() + 0.5;
        for (double[] c : clicks) {
            double[] d = TravelClock.unit(c[0] - x, c[1] - y, c[2] - z);
            ticks += TravelPace.HOP_TICKS + (look == null ? 0 : TravelClock.bend(TravelClock.angle(look, d)));
            look = d;
            x = c[0];
            y = c[1];
            z = c[2];
        }
        int floor = FlightPilot.groundBelow(free, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        if (floor == Integer.MIN_VALUE) {
            return new Leg(-1, clicks.size(), ms, "fell");
        }
        ticks += PathSettings.fallTicks(y - floor) + TravelClock.LANDING;
        BlockPos at = new BlockPos((int) Math.floor(x), floor, (int) Math.floor(z));
        if (at.equals(to)) {
            return new Leg(ticks, clicks.size(), ms, "");
        }
        PathResult rest = Pathfinder.search(snap, at, goal(), old(), () -> false, System.nanoTime());
        Leg on = price(rest);
        return on.there() ? new Leg(ticks + on.ticks(), clicks.size(), ms + on.searchMs(), on.note()) : new Leg(-1, clicks.size(), ms, "no way on");
    }

    /** The old planned flights: 16 directions, 4 pitches, 4 hops ("AOTV: Aerial"). */
    Leg aerial() {
        PathSettings s = old();
        OldFlights grid = new OldFlights(snap, s, range);
        PathResult r = Pathfinder.search(grid, from, goal(), s, () -> false, System.nanoTime());
        List<PathNode> nodes = new ArrayList<>();
        for (PathNode n : r.nodes()) {
            nodes.add(n.move() == PathNode.Move.FLIGHT ? grid.flights.get(nodes.getLast().pos().asLong() + " " + n.pos().asLong()) : n);
        }
        return price(new PathResult(r.status(), nodes, r.explored(), r.millis(), r.reason()));
    }

    /** What a planned path takes, or -1 when it does not get there. */
    Leg price(PathResult r) {
        if (r.status() == PathResult.Status.FOUND && r.nodes().size() == 1) {
            return new Leg(0, 0, r.millis(), "");
        }
        if (r.status() != PathResult.Status.FOUND) {
            return new Leg(-1, 0, r.millis(), r.status() + " " + r.reason());
        }
        double ticks = 0;
        int hops = 0;
        StringBuilder note = new StringBuilder();
        List<PathNode> path = r.nodes();
        int at = 0;
        for (int i = 1; i < path.size(); i++) {
            PathNode n = path.get(i);
            if (n.move() != PathNode.Move.FLIGHT) {
                continue;
            }
            PathNode launch = path.get(i - 1);
            ticks += run(path.subList(at, i), note) + TravelClock.TAKE_OFF;
            double feet = launch.y() - 1 + BlockClass.top(snap.get(launch.x(), launch.y() - 1, launch.z()));
            FlightPilot.Flown f = FlightPilot.fly(free, n, launch.x() + 0.5, feet, launch.z() + 0.5, range, 0);
            if (!f.landed()) {
                note.append(" flight missed ").append(launch.pos().toShortString()).append(" to ").append(n.pos().toShortString());
                ticks += 40; // a new plan from wherever that ended
            }
            double[] look = null;
            double x = launch.x() + 0.5, y = launch.y(), z = launch.z() + 0.5;
            for (int[] l : f.landings()) {
                double[] d = TravelClock.unit(l[0] + 0.5 - x, l[1] - y, l[2] + 0.5 - z);
                ticks += TravelPace.HOP_TICKS + (look == null ? 0 : TravelClock.bend(TravelClock.angle(look, d)));
                look = d;
                x = l[0] + 0.5;
                y = l[1];
                z = l[2] + 0.5;
            }
            hops += f.clicks();
            ticks += f.fell();
            ticks += PathSettings.fallTicks(Math.max(0, y - n.y())) + TravelClock.LANDING;
            at = i;
        }
        ticks += run(path.subList(at, path.size()), note);
        return new Leg(ticks, hops, r.millis(), note.toString());
    }

    /** A stretch on foot in the simulator; by {@link TravelClock} when the simulated player gets stuck on it. */
    private double run(List<PathNode> path, StringBuilder note) {
        if (path.size() < 2) {
            return 0;
        }
        List<PathNode> p = new ArrayList<>(path);
        SimWalk.Result r = SimWalk.walk(world, p, stats, 3000);
        if (r.arrived()) {
            return r.ticks();
        }
        note.append(" sim: ").append(r.why());
        return TravelClock.time(new Pathfinder.Grid(snap, now()), p).ticks() * 1.3;
    }

    static List<PathNode.Hop> hops(int[][] chain, int k, float yaw, float pitch) {
        List<PathNode.Hop> out = new ArrayList<>();
        for (int i = 0; i < k; i++) {
            out.add(new PathNode.Hop(chain[i][0], chain[i][1], chain[i][2], yaw, pitch));
        }
        return out;
    }

    /** The search of the old Aerial mode: walking moves plus chains of up to 4 hops in one direction from the ground. */
    static final class OldFlights extends Pathfinder.Grid {
        private static final float[] PITCHES = {-30f, -12f, 0f, 20f};
        private final double range;
        /** The flight behind each edge, by launch and landing. */
        final java.util.Map<String, PathNode> flights = new java.util.HashMap<>();
        private final java.util.Map<String, Double> cheapest = new java.util.HashMap<>();

        OldFlights(BlockSnapshot snap, PathSettings s, double range) {
            super(snap, s);
            this.range = range;
        }

        @Override
        void neighbours(int x, int y, int z, List<Pathfinder.Edge> out) {
            super.neighbours(x, y, z, out);
            if (water(x, y, z) || !floor(x, y, z)) {
                return;
            }
            double feet = y - 1 + BlockClass.top(snap.get(x, y - 1, z));
            for (int yi = 0; yi < 16; yi++) {
                for (float pitch : PITCHES) {
                    int[][] c = Transmission.chain(free, x + 0.5, feet, z + 0.5, yi * 22.5f, pitch, range, 4);
                    for (int k = 1; k <= c.length; k++) {
                        int[] l = c[k - 1];
                        int ly = Math.hypot(l[0] - x, l[2] - z) < 4 ? Integer.MIN_VALUE : landing(l[0], l[1], l[2]);
                        if (ly != Integer.MIN_VALUE) {
                            double cost = k * (0.9 + 0.02 * 22) + PathSettings.fallTicks(l[1] - ly) * PathSettings.BLOCKS_PER_TICK + 0.5;
                            out.add(new Pathfinder.Edge(l[0], ly, l[2], cost + penalty(l[0], ly, l[2]), PathNode.Move.FLIGHT));
                            String key = BlockPos.asLong(x, y, z) + " " + BlockPos.asLong(l[0], ly, l[2]);
                            if (cost < cheapest.getOrDefault(key, Double.MAX_VALUE)) {
                                cheapest.put(key, cost);
                                flights.put(key, new PathNode(l[0], ly, l[2], PathNode.Move.FLIGHT, yi * 22.5f, pitch, k,
                                        hops(c, k, yi * 22.5f, pitch)));
                            }
                        }
                    }
                }
            }
        }
    }
}
