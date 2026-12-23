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

    private static FarmRoute route(List<double[]> places) {
        int n = places.size();
        double[][] cost = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                cost[i][j] = Math.hypot(places.get(i)[0] - places.get(j)[0], places.get(i)[2] - places.get(j)[2]);
            }
        }
        return new FarmRoute(places, cost);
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
        Player p = new Player(route(grid(6)), 8, spots);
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

    /** A few points close together, and more a good way off: once those are done it goes there, not to and fro between them. */
    @Test
    void doesNotGoToAndFroBetweenPointsItHasJustLeft() {
        List<double[]> places = new ArrayList<>();
        for (double x : new double[] {0, 7, 14, 62, 70, 78, 90, 100}) {
            places.add(new double[] {x, 0, 0});
        }
        FarmRoute r = route(places);
        double x = 0;
        List<Integer> gone = new ArrayList<>();
        java.util.Map<Integer, Long> left = new java.util.HashMap<>();
        for (long now = 1_000_000; now < 1_120_000; now += 50) {
            r.mobAt(3, 0, 5);
            r.playerAt(x, 0, 0, now);
            int to = r.next(now);
            if (gone.isEmpty() || gone.getLast() != to) {
                assertTrue(now - left.getOrDefault(to, 0L) > 5_000, "back to " + to + " at once after " + gone);
                gone.add(to);
            }
            for (int i = 0; i < places.size(); i++) {
                if (Math.abs(places.get(i)[0] - x) < FarmRoute.VISIT) {
                    left.put(i, now);
                }
            }
            x += Math.clamp(r.at(to)[0] - x, -0.7, 0.7);
        }
    }

    @Test
    void groundThatStaysEmptyIsLeftOut() {
        FarmRoute r = route(grid(1));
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
        FarmRoute r = route(grid(2));
        r.playerAt(0, 0, 0, 1_000_000);
        r.next(1_000_000);
        assertEquals(21, r.loop().size(), "within 24 blocks of the start");
        assertTrue(r.length() <= 240, "21 points 10 apart: " + r.length());
    }

    @Test
    void aPointWithNoWayIsLeftOut() {
        FarmRoute r = route(grid(1));
        r.playerAt(0, 0, 0, 1_000_000);
        int to = r.next(1_000_000);
        assertEquals(to, r.next(1_000_050), "keeps going to the same point");
        r.failed(to, 1_000_100);
        r.next(1_000_100);
        assertFalse(r.loop().contains(to));
    }

    /** Three floors of 5 by 5 points, 20 blocks apart in height, joined by a long stair at one corner. */
    private static List<double[]> storeys() {
        List<double[]> out = new ArrayList<>();
        for (int f = 0; f < 3; f++) {
            for (int x = 0; x < 5; x++) {
                for (int z = 0; z < 5; z++) {
                    out.add(new double[] {x * 10, f * 20, z * 10});
                }
            }
        }
        return out;
    }

    private static double[][] storeyCost(List<double[]> places) {
        int n = places.size();
        double[][] cost = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                double[] a = places.get(i), b = places.get(j);
                double up = Math.abs(a[1] - b[1]);
                cost[i][j] = up == 0 ? Math.hypot(a[0] - b[0], a[2] - b[2])
                        : Math.hypot(a[0], a[2]) + up * 3 + Math.hypot(b[0], b[2]);
            }
        }
        return cost;
    }

    @Test
    void eachStoreyIsAFloorAndAStairIsNone() {
        List<double[]> places = storeys();
        int[] of = FarmRoute.floors(places, storeyCost(places));
        for (int i = 0; i < of.length; i++) {
            assertEquals(i / 25, of[i], "point " + i);
        }
        // A lone landing on the stair between the first two belongs to the floor it is nearest to on foot.
        places.add(new double[] {-5, 5, 0});
        double[][] cost = new double[76][76];
        double[][] old = storeyCost(places.subList(0, 75));
        for (int i = 0; i < 75; i++) {
            System.arraycopy(old[i], 0, cost[i], 0, 75);
            double[] a = places.get(i);
            cost[i][75] = cost[75][i] = Math.hypot(a[0], a[2]) + (a[1] == 0 ? 15 : a[1] == 20 ? 45 : 105);
        }
        assertEquals(0, FarmRoute.floors(places, cost)[75]);
    }

    /** Walks from point to point at 8 blocks a second and counts floor changes and the laps in between. */
    private static int[] tour(FarmRoute r, List<double[]> places, double[][] cost, long ms, java.util.function.IntPredicate mobs) {
        long now = 1_000_000;
        long end = now + ms;
        int at = 0;
        int changes = 0;
        boolean[] seen = new boolean[places.size()];
        while (now < end) {
            seen[at] = true;
            double[] p = places.get(at);
            if (mobs.test(at)) {
                r.mobAt(p[0], p[1], p[2]);
            }
            r.playerAt(p[0], p[1], p[2], now);
            int to = r.next(now);
            assertTrue(to >= 0, "nowhere to go");
            changes += places.get(to)[1] == p[1] ? 0 : 1;
            now += Math.max(50, (long) (cost[at][to] / 8 * 1000));
            at = to;
        }
        int visited = 0;
        for (boolean s : seen) {
            visited += s ? 1 : 0;
        }
        return new int[] {changes, visited};
    }

    @Test
    void aFloorIsWalkedBeforeTheNextOne() {
        List<double[]> places = storeys();
        double[][] cost = storeyCost(places);
        int[] t = tour(new FarmRoute(places, cost), places, cost, 600_000, i -> i % 3 == 0);
        System.out.println("[farm route] three floors, 10 min: " + t[0] + " floor changes, " + t[1] + " of 75 points seen");
        assertEquals(75, t[1], "every floor gets its turn");
        assertTrue(t[0] <= 600_000 / 25_000, "climbs too often: " + t[0]);
    }

    @Test
    void anEmptyFloorIsLeftForTheOnesWithMobs() {
        List<double[]> places = storeys();
        double[][] cost = storeyCost(places);
        int[] looks = new int[3];
        tour(new FarmRoute(places, cost), places, cost, 600_000, i -> {
            looks[i / 25]++;
            return i >= 25 && i % 3 == 0;
        });
        System.out.println("[farm route] first floor empty, 10 min: points walked per floor " + java.util.Arrays.toString(looks));
        assertTrue(looks[0] * 4 < looks[0] + looks[1] + looks[2], "too long on the empty floor: " + java.util.Arrays.toString(looks));
    }

    @Test
    void aMobOnTheFloorAboveIsNoReasonToStayHere() {
        List<double[]> places = storeys();
        double[][] cost = storeyCost(places);
        FarmRoute r = new FarmRoute(places, cost);
        long now = 1_000_000;
        for (int visit = 0; visit < FarmRoute.EMPTY_VISITS; visit++, now += FarmRoute.RESPAWN_MS + 1_000) {
            r.playerAt(0, 0, 0, now);
            r.mobAt(0, 14, 0); // on the way up, right above
        }
        r.next(now);
        assertFalse(r.loop().contains(0), "a point that was empty every time stays in the round");
    }

    /** Eight points on a circle, {@code 24} blocks across, 0 in the south and on towards the west. */
    private static FarmRoute circle() {
        List<double[]> at = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45);
            at.add(new double[] {-24 * Math.sin(a), 70, 24 * Math.cos(a)});
        }
        double[][] cost = new double[8][8];
        for (int i = 0; i < 8; i++) {
            for (int j = 0; j < 8; j++) {
                cost[i][j] = Math.hypot(at.get(i)[0] - at.get(j)[0], at.get(i)[2] - at.get(j)[2]);
            }
        }
        FarmRoute r = new FarmRoute(at, cost);
        at.forEach(p -> r.mobAt(p[0], p[1], p[2]));
        return r;
    }

    @Test
    void afterAFightTheRoundGoesOnTheWayThePlayerIsHeading() {
        for (int side : new int[] {1, -1}) {
            FarmRoute r = circle();
            double[] start = r.at(0);
            r.playerAt(start[0], start[1], start[2], 1000);
            r.next(1000);
            // The point on that side of the start, and the way there.
            double[] ahead = r.at(side == 1 ? 1 : 7);
            double yaw = Math.toDegrees(Math.atan2(-(ahead[0] - start[0]), ahead[2] - start[2]));
            r.resume(start[0], start[2], yaw, 2000);
            assertEquals(side == 1 ? 1 : 7, r.next(2000));
            // And on that way round, the whole lap.
            List<Integer> lap = new ArrayList<>();
            long now = 2000;
            for (int k = 0; k < 7; k++) {
                int i = r.next(now);
                lap.add(i);
                now += 4000;
                r.playerAt(r.at(i)[0], r.at(i)[1], r.at(i)[2], now);
            }
            assertEquals(side == 1 ? List.of(1, 2, 3, 4, 5, 6, 7) : List.of(7, 6, 5, 4, 3, 2, 1), lap);
        }
    }
}
