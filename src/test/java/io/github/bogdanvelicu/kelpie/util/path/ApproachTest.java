package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.RegionWorld;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Direct teleport travel ({@link Approach}) on the cached Dwarven Mines, over trips where
 * the route-following flights struggled: how many clicks it takes and how close they get before the walk on foot.
 */
class ApproachTest {
    private static RegionWorld world;

    @BeforeAll
    static void load() throws IOException {
        var cache = RegionWorld.minesCache();
        Assumptions.assumeTrue(cache != null, "no Mines cache here");
        world = new RegionWorld(cache);
    }

    private static Transmission.Free free() {
        return (x, y, z) -> (BlockClass.of(world.state(x, y, z)) & BlockClass.PASSABLE) != 0;
    }

    /**
     * A trip as the walker makes it: clicks along a line, walking where no click gets on; when stuck, a new line from
     * where the player stands (as the walker does), up to {@code lines} times. The blocks of line left at the end are
     * walked by the ground planner.
     */
    private static double trip(String name, int[] from, int[] to) {
        int clicks = 0, lines = 0;
        double walked = 0, left = 0;
        long routeMs = 0, t0;
        int[] at = from;
        while (lines < 3) {
            t0 = System.nanoTime();
            List<int[]> line = OpenAir.route(world::state, at, to, () -> false);
            routeMs += (System.nanoTime() - t0) / 1_000_000;
            System.out.printf(Locale.ROOT, "[approach]   line %d: %d explored, %d ms%n", lines + 1, OpenAir.lastExplored, (System.nanoTime() - t0) / 1_000_000);
            lines++;
            if (line == null) {
                break;
            }
            double[] arc = OpenAir.arc(line);
            double[] w = new double[1];
            List<double[]> cs = Approach.simulate(free(), line, 12, 8, 80, w, false);
            clicks += cs.size();
            walked += w[0];
            left = cs.isEmpty() ? arc[arc.length - 1] : cs.getLast()[3];
            if (left <= 8 || cs.isEmpty()) {
                break;
            }
            double[] last = cs.getLast();
            int floor = FlightPilot.groundBelow(free(), (int) Math.floor(last[0]), (int) Math.floor(last[1]), (int) Math.floor(last[2]));
            at = new int[] {(int) Math.floor(last[0]), floor == Integer.MIN_VALUE ? (int) last[1] : floor, (int) Math.floor(last[2])};
        }
        System.out.printf(Locale.ROOT, "[approach] %s: %d lines (%d ms), %d clicks, %.0f walked along, %.0f blocks left"
                + " for the ground planner%n", name, lines, routeMs, clicks, walked, left);
        return left;
    }

    @Test
    void reportTrips() {
        // Village to Rampart's Quarry (21 s, 4 re-paths on the planned flights).
        double a = trip("village -> rampart's quarry", new int[] {-27, 200, -122}, new int[] {-119, 150, -32});
        // Rampart's Quarry to the Royal Mines vein (failed: walk between graph nodes).
        double b = trip("rampart's -> royal mines", new int[] {-133, 174, -49}, new int[] {111, 160, 22});
        // A few more trips across the Mines.
        trip("village -> royal mines", new int[] {-27, 200, -122}, new int[] {111, 160, 22});
        trip("royal mines -> village", new int[] {111, 160, 22}, new int[] {-27, 200, -122});
        trip("rampart's -> lava springs", new int[] {-119, 150, -32}, new int[] {50, 200, -11});
        trip("cliffside -> upper mines", new int[] {30, 128, 40}, new int[] {-121, 170, -61});
        assertTrue(a < 12 && b < 12, "clicks carry the trip to its last few blocks");
    }

    /**
     * A waypoint on a ledge 14 blocks above the floor, behind a pillar and under a low ceiling.
     * The clicks ended in the air beside it and the player fell; from anywhere around it, falling a little between
     * clicks, two more (three from the floor) go onto it.
     */
    @Test
    void lastClicksGoOntoTheLedge() {
        int[] end = {98, 129, 129};
        double[][] from = {{98.5, 125, 131.5}, {98.5, 122, 131.5}, {97.5, 117.5, 133.5}, {98.5, 115, 129.5}, {100.5, 115, 128.5}};
        for (double[] f : from) {
            double x = f[0], y = f[1], z = f[2];
            StringBuilder way = new StringBuilder();
            boolean there = false;
            long t0 = System.nanoTime();
            for (int i = 0; i < 3 && !there; i++) {
                FlightPilot.Click c = FlightPilot.finish(free(), end, 1, x, y, z, 194, -72, 12, (a, b) -> true);
                while (c == null && free().free((int) Math.floor(x), (int) Math.floor(y - 0.5), (int) Math.floor(z))) {
                    y -= 0.5; // nothing from up here: the walker looks again on the way down
                    c = FlightPilot.finish(free(), end, 1, x, y, z, 194, -72, 12, (a, b) -> true);
                }
                if (c == null) {
                    break;
                }
                int[] l = c.landing();
                int floor = FlightPilot.groundBelow(free(), l[0], l[1], l[2]);
                way.append(String.format(Locale.ROOT, " -> %d,%d,%d", l[0], l[1], l[2]));
                there = Math.abs(l[0] - end[0]) <= 1 && Math.abs(l[2] - end[2]) <= 1 && Math.abs(floor - end[1]) <= 1;
                x = l[0] + 0.5;
                y = Math.max(floor, l[1] - 0.8);
                z = l[2] + 0.5;
            }
            System.out.printf(Locale.ROOT, "[approach] ledge from %.1f %.1f %.1f:%s %s (%d ms)%n", f[0], f[1], f[2], way,
                    there ? "on it" : "NOT THERE", (System.nanoTime() - t0) / 1_000_000);
            assertTrue(there, "never got onto the ledge from " + java.util.Arrays.toString(f) + ":" + way);
        }
    }

    /**
     * The only way into the Goblin Burrows climbs above the open-air search's reach, so the line
     * stopped in a dead end beside them. The ground route (it knows the tunnels), straightened through open air, is
     * clicked instead: the walker's fallback ({@link PathExecutor#straightened}).
     */
    @Test
    void goblinBurrowsByTheStraightenedGroundRoute() {
        int[] from = {43, 135, 22}, to = {-120, 142, 114};
        List<int[]> open = OpenAir.route(world::state, from, to, () -> false);
        double gap = open == null ? Double.MAX_VALUE : Math.sqrt(Math.pow(open.getLast()[0] - to[0], 2)
                + Math.pow(open.getLast()[1] - to[1], 2) + Math.pow(open.getLast()[2] - to[2], 2));
        System.out.printf(Locale.ROOT, "[approach] burrows: the open-air line ends %.0f blocks short%n", gap);
        BlockSnapshot snap = world.snapshot(-200, 90, -60, 100, 220, 180);
        PathResult r = Pathfinder.search(snap, new net.minecraft.core.BlockPos(from[0], from[1], from[2]),
                Goal.near(new net.minecraft.core.BlockPos(to[0], to[1], to[2]), 3),
                new PathSettings().maxRange(512).timeoutMs(8000).maxNodes(2_000_000), () -> false, System.nanoTime());
        assertTrue(r.usable(), "no ground route: " + r.reason());
        List<int[]> line = Approach.straightened(world::state, r.nodes());
        double[] arc = OpenAir.arc(line);
        double[] walked = new double[1];
        List<double[]> cs = Approach.simulate(free(), line, 12, 8, 80, walked, false);
        double left = cs.isEmpty() ? arc[arc.length - 1] : cs.getLast()[3];
        System.out.printf(Locale.ROOT, "[approach] burrows: ground route %d nodes -> %.0f-block line, %d clicks, %.0f walked,"
                + " %.0f left%n", r.nodes().size(), arc[arc.length - 1], cs.size(), walked[0], left);
        assertTrue(cs.size() >= 10, "few clicks along the straightened route");
        assertTrue(left < 12, left + " blocks left for the ground planner");
    }
}
