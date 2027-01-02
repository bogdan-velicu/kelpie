package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Up onto a floor with nothing under its edge. A mob on such a deck, a jump away for a player with Jump Boost, was "no way" to
 * the farm, which walked past it.
 */
class DeckJumpTest {
    @BeforeAll
    static void boot() {
        TravelCompareTest.boot();
    }

    /** Ground below y 100 and a deck one block thick from x 6 on, {@code up} blocks above it. */
    private static TravelCompareTest.Solid deck(int up) {
        return (x, y, z) -> y < 100 || y == 99 + up && x >= 6 && Math.abs(z) <= 6;
    }

    private static PathSettings player(int boost) {
        return new PathSettings().allowWater(false).stepHeight(1.2f).runSpeed(0.4 * PathSettings.RUN_PER_SPEED).applyJumpBoost(boost - 1);
    }

    private static PathResult plan(TravelCompareTest.Solid w, PathSettings s, int up) {
        BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> w.at(x, y, z) ? TravelCompareTest.stone : TravelCompareTest.air, -30, 80, -30, 40, 130, 30);
        return Pathfinder.search(snap, new BlockPos(0, 100, 0), Goal.block(new BlockPos(9, 100 + up, 0)), s, () -> false, System.nanoTime());
    }

    @Test
    void jumpsOntoADeckAsHighAsTheBoostGoes() {
        List<String> wrong = new ArrayList<>();
        Random rnd = new Random(5);
        for (int up = 3; up <= 5; up++) {
            PathResult r = plan(deck(up), player(6), up);
            assertEquals(PathResult.Status.FOUND, r.status(), up + " up");
            for (double speed : new double[] {0.1, 0.25, 0.4}) {
                for (int i = 0; i < 6; i++) {
                    SimWalk.Result w = SimWalk.walk(new TravelCompareTest.MadeUp(deck(up)), r.nodes(), new MoveSim.Stats(speed, 6, 1.2f), 300,
                            new Vec3(0.5 + rnd.nextDouble(-0.25, 0.25), 100, 0.5 + rnd.nextDouble(-0.25, 0.25)), rnd.nextFloat(-180, 180));
                    if (!w.arrived()) {
                        wrong.add(up + " up at " + speed + ": " + w);
                    }
                }
            }
        }
        assertTrue(wrong.isEmpty(), wrong.toString());
    }

    @Test
    void notHigherAndNotWithoutTheBoost() {
        assertTrue(plan(deck(8), player(6), 8).status() != PathResult.Status.FOUND, "8 up");
        assertTrue(plan(deck(4), player(0), 4).status() != PathResult.Status.FOUND, "no Jump Boost");
    }

    @Test
    void aRoofOverTheTakeOffStopsIt() {
        TravelCompareTest.Solid w = (x, y, z) -> deck(4).at(x, y, z) || y == 105 && !(x >= 6 && Math.abs(z) <= 6);
        assertTrue(plan(w, player(6), 4).status() != PathResult.Status.FOUND);
    }

    /** The ground is copied up to a height; the rock that may go on above it is not open air to climb into. */
    @Test
    void nothingIsPlannedAboveTheCopy() {
        TravelCompareTest.Solid w = deck(4);
        BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> w.at(x, y, z) ? TravelCompareTest.stone : TravelCompareTest.air, -30, 80, -30, 40, 103, 30);
        Pathfinder.Grid g = new Pathfinder.Grid(snap, player(6));
        assertTrue(g.walkable(0, 100, 0));
        assertTrue(!g.passable(0, 112, 0), "above the copy");
        PathResult r = Pathfinder.search(snap, new BlockPos(0, 100, 0), Goal.block(new BlockPos(9, 112, 0)), player(6), () -> false, System.nanoTime());
        assertTrue(r.status() != PathResult.Status.FOUND);
    }
}
