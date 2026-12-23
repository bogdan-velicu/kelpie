package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What {@link TravelPlanner} decides, and whether {@link FlightPilot} can fly it when things go a little differently. */
class TravelPlannerTest {
    /** 14 wide and 30 deep at x 30, the only bridge 50 blocks off. */
    private static final TravelCompareTest.Solid RAVINE = (x, y, z) -> x >= 30 && x < 44 && !(z >= 50 && z < 54) ? y < 70 : y < 100;
    private static final TravelCompareTest.Solid PLAIN = (x, y, z) -> y < 100;
    /** The same ravine with no bridge at all, and no bottom. */
    private static final TravelCompareTest.Solid GAP = (x, y, z) -> (x < 30 || x >= 44) && y < 100;
    private static final BlockPos FROM = new BlockPos(0, 100, 0);
    private static final BlockPos TO = new BlockPos(70, 100, 0);

    @BeforeAll
    static void boot() {
        TravelCompareTest.boot();
    }

    private static PathSettings player(double speed) {
        return new PathSettings().allowWater(false).runSpeed(speed * PathSettings.RUN_PER_SPEED).flight(8, 22);
    }

    private static BlockSnapshot snap(TravelCompareTest.Solid w) {
        return BlockSnapshot.of((x, y, z) -> w.at(x, y, z) ? TravelCompareTest.stone : TravelCompareTest.air, -40, 40, -60, 130, 160, 80);
    }

    private static PathResult plan(TravelCompareTest.Solid w, PathSettings s, BlockPos to) {
        return TravelPlanner.plan(snap(w), FROM, Goal.block(to), s, () -> false, System.nanoTime());
    }

    private static List<PathNode> flights(PathResult r) {
        return r.nodes().stream().filter(n -> n.move() == PathNode.Move.FLIGHT).toList();
    }

    @Test
    void aFastPlayerRunsOverOpenGround() {
        assertEquals(0, plan(PLAIN, player(0.4), TO).hops());
    }

    @Test
    void aSlowOneTeleports() {
        assertTrue(plan(PLAIN, player(0.1), TO).hops() > 4);
    }

    @Test
    void runsToTheEdgeAndFliesAcross() {
        PathResult r = plan(RAVINE, player(0.4), TO);
        assertEquals(PathResult.Status.FOUND, r.status());
        assertEquals(1, flights(r).size(), "one flight, no going up and down: " + r.nodes());
        int at = r.nodes().indexOf(flights(r).getFirst());
        assertTrue(r.nodes().get(at - 1).x() >= 15, "runs most of the way to the edge first: " + r.nodes());
        assertTrue(flights(r).getFirst().x() >= 44, "lands on the other side");
    }

    @Test
    void staysOnFootWhenTeleportingIsNotAllowed() {
        PathResult r = plan(RAVINE, player(0.4).flight(0, 0), TO);
        assertEquals(PathResult.Status.FOUND, r.status());
        assertEquals(0, r.hops());
        assertTrue(r.nodes().stream().anyMatch(n -> n.z() >= 50), "over the bridge");
        assertEquals(PathResult.Status.PARTIAL, plan(GAP, player(0.4).flight(0, 0), TO).status());
    }

    @Test
    void aGapWithNoWayRoundIsFlown() {
        PathResult r = plan(GAP, player(0.4), TO);
        assertEquals(PathResult.Status.FOUND, r.status());
        assertTrue(r.hops() > 0);
    }

    @Test
    void noFlightTheManaDoesNotReachFor() {
        // One hop is not enough for the ravine, and none is spare.
        PathResult r = plan(RAVINE, player(0.4).mana(0, 0, 30), TO);
        assertEquals(PathResult.Status.FOUND, r.status());
        assertEquals(0, r.hops());
        assertTrue(plan(RAVINE, player(0.4).mana(1000, 1, 1000), TO).hops() > 0);
    }

    @Test
    void manaThatIsShortIsSavedForWhereItCounts() {
        int rich = plan(RAVINE, player(0.1), TO).hops();
        PathResult poor = plan(RAVINE, player(0.1).mana(110, 0.2, 200), TO);
        assertTrue(poor.hops() < rich, poor.hops() + " of " + rich);
    }

    /** Mana for a dozen hops on a trip of twenty: they are spent, and so is what comes back on the way. */
    @Test
    void shortManaIsSpentButNeverWaitedForLong() {
        BlockPos far = new BlockPos(200, 100, 0);
        BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> y < 100 ? TravelCompareTest.stone : TravelCompareTest.air, -30, 60, -40, 240, 160, 40);
        double last = Double.MAX_VALUE;
        for (double spare : new double[] {0, 140, 270, 540}) {
            PathSettings s = player(0.1).mana(spare, 0.54, 540);
            PathResult r = TravelPlanner.plan(snap, FROM, Goal.block(far), s, () -> false, System.nanoTime());
            assertEquals(PathResult.Status.FOUND, r.status());
            assertTrue(r.ticks() < last - 20 || last == Double.MAX_VALUE, spare + " mana: " + r.ticks() + " ticks, with less " + last);
            assertTrue(r.hops() >= Math.floor(spare / 22), spare + " mana: only " + r.hops() + " hops");
            last = r.ticks();
        }
    }

    /** One flight takes more than all the mana there can be: it lands on the way instead of not flying at all. */
    @Test
    void aLongFlightIsBrokenWhereTheManaEnds() {
        BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> y < 100 ? TravelCompareTest.stone : TravelCompareTest.air, -30, 60, -40, 240, 160, 40);
        PathResult r = TravelPlanner.plan(snap, FROM, Goal.block(new BlockPos(200, 100, 0)), player(0.1).mana(200, 1, 200),
                () -> false, System.nanoTime());
        assertTrue(r.hops() >= 8, "flies with what it has: " + r.hops());
        for (PathNode n : flights(r)) {
            assertTrue(n.hops() <= 200 / (22 - 6), "one flight of " + n.hops() + " hops");
        }
    }

    /** Off the middle of the launch block and a tick early or late with every click, flights still land. */
    @Test
    void flightsLandFromALittleOff() {
        for (TravelCompareTest.Terrain w : TravelCompareTest.terrains()) {
            for (double speed : new double[] {0.1, 0.4}) {
                BlockSnapshot snap = snap(w.solid());
                Transmission.Free free = Transmission.Free.of(new TravelCompareTest.MadeUp(w.solid()));
                PathResult r = TravelPlanner.plan(snap, w.from(), Goal.block(w.to()), player(speed), () -> false, System.nanoTime());
                int flown = 0;
                int landed = 0;
                for (int i = 1; i < r.nodes().size(); i++) {
                    PathNode n = r.nodes().get(i);
                    if (n.move() != PathNode.Move.FLIGHT) {
                        continue;
                    }
                    PathNode from = r.nodes().get(i - 1);
                    for (int late = -1; late <= 1; late++) {
                        for (double[] off : new double[][] {{0, 0}, {0.3, 0}, {-0.3, 0}, {0, 0.3}, {0, -0.3}}) {
                            flown++;
                            boolean ok = FlightPilot.fly(free, n, from.x() + 0.5 + off[0], from.y(), from.z() + 0.5 + off[1], 8, late).landed();
                            landed += ok ? 1 : 0;
                            assertTrue(ok || late != 0 || off[0] != 0 || off[1] != 0, w.name() + ": misses just as planned: " + n);
                        }
                    }
                }
                assertTrue(landed >= flown * 0.9, w.name() + " at " + speed + ": " + landed + " of " + flown + " landed");
            }
        }
    }
}
