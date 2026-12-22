package io.github.bogdanvelicu.kelpie.modules.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FarmRouteTest {
    /** Open ground: points on a grid 10 apart, the start (0, 0) first. */
    private static List<double[]> grid(int half) {
        List<double[]> out = new ArrayList<>();
        out.add(new double[] {0, 0, 0});
        for (int x = -half; x <= half; x++) {
            for (int z = -half; z <= half; z++) {
                if (x != 0 || z != 0) {
                    out.add(new double[] {x * 10, 0, z * 10});
                }
            }
        }
        return out;
    }

    private static FarmRoute route(List<double[]> places, double radius) {
        int n = places.size();
        double[][] cost = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                cost[i][j] = Math.hypot(places.get(i)[0] - places.get(j)[0], places.get(i)[2] - places.get(j)[2]);
            }
        }
        return new FarmRoute(places, cost, radius);
    }

    /** Walks the route; a spot's mob is there when the player comes near, and again a minute after it died. */
    private static final class Player {
        final FarmRoute route;
        final double speed;
        final List<double[]> spots;
        final long[] ready;
        final int[] kills;
        double x, z;
        long now = 1_000_000;
        long still;

        Player(FarmRoute route, double speed, List<double[]> spots) {
            this.route = route;
            this.speed = speed;
            this.spots = spots;
            this.ready = new long[spots.size()];
            this.kills = new int[spots.size()];
        }

        void walk(long ms) {
            for (long end = now + ms; now < end; now += 50) {
                for (int i = 0; i < ready.length; i++) {
                    if (now >= ready[i] && Math.hypot(spots.get(i)[0] - x, spots.get(i)[2] - z) < 12) {
                        route.mobAt(spots.get(i)[0], 0, spots.get(i)[2]);
                        kills[i]++;
                        ready[i] = now + 60_000;
                    }
                }
                route.playerAt(x, 0, z, now);
                int to = route.next(now);
                double dx = to < 0 ? 0 : route.at(to)[0] - x;
                double dz = to < 0 ? 0 : route.at(to)[2] - z;
                double d = Math.hypot(dx, dz);
                if (d < 1e-9) {
                    still += 50;
                    continue;
                }
                x += dx / d * Math.min(d, speed / 20);
                z += dz / d * Math.min(d, speed / 20);
            }
        }
    }

    @Test
    void neverStandsStillAndKeepsComingBackToEverySpot() {
        List<double[]> spots = List.of(new double[] {20, 0, 0}, new double[] {40, 0, 10}, new double[] {30, 0, -30},
                new double[] {-20, 0, 20}, new double[] {0, 0, 40});
        Player p = new Player(route(grid(6), 60), 8, spots);
        p.walk(600_000);
        int[] before = p.kills.clone();
        p.walk(600_000);
        assertEquals(0, p.still);
        System.out.println("[farm route] kills per spot in 20 min " + java.util.Arrays.toString(p.kills) + ", round of "
                + p.route.loop().size() + " points, " + Math.round(p.route.length()) + " blocks");
        for (int i = 0; i < before.length; i++) {
            assertTrue(p.kills[i] - before[i] >= 3, "spot " + i + " in the second 10 min: " + (p.kills[i] - before[i]));
        }
    }

    @Test
    void groundThatStaysEmptyIsLeftOut() {
        FarmRoute r = route(grid(1), 24);
        int far = 1; // (-10, -10)
        long now = 1_000_000;
        for (int visit = 0; visit < FarmRoute.EMPTY_VISITS; visit++, now += FarmRoute.RESPAWN_MS + 1_000) {
            r.playerAt(-10, 0, -10, now);
            r.mobAt(20, 0, 10); // keeps the points on the other side
            r.playerAt(10, 0, 10, now + 10);
        }
        r.next(now);
        assertFalse(r.loop().contains(far));
        assertTrue(r.loop().stream().anyMatch(i -> r.at(i)[0] == 10 && r.at(i)[2] == 10));
    }

    @Test
    void theRoundIsShort() {
        FarmRoute r = route(grid(2), 24);
        r.playerAt(0, 0, 0, 1_000_000);
        r.next(1_000_000);
        assertEquals(21, r.loop().size(), "within 24 blocks of the start");
        assertTrue(r.length() <= 240, "21 points 10 apart: " + r.length());
    }

    @Test
    void aPointWithNoWayIsLeftOut() {
        FarmRoute r = route(grid(1), 24);
        r.playerAt(0, 0, 0, 1_000_000);
        int to = r.next(1_000_000);
        assertEquals(to, r.next(1_000_050), "keeps going to the same point");
        r.failed(to, 1_000_100);
        r.next(1_000_100);
        assertFalse(r.loop().contains(to));
    }
}
