package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Teleporting back the way the player came: planned out of a pit, and clicked from a roof. */
class TurnBackTest {
    /** A pit 22 deep and 15 across in a plateau; far below the pit's floor, past the edge, the goal. */
    private static final TravelCompareTest.Solid PIT = (x, y, z) -> Math.abs(x) <= 7 && Math.abs(z) <= 7 ? y < 100 : x < 50 ? y < 122 : y < 80;

    @BeforeAll
    static void boot() {
        Mc.boot();
        TravelCompareTest.air = Blocks.AIR.defaultBlockState();
        TravelCompareTest.stone = Blocks.STONE.defaultBlockState();
    }

    @Test
    void aPitIsLeftStraightUpAlsoTowardALowerGoal() {
        BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> PIT.at(x, y, z) ? TravelCompareTest.stone : TravelCompareTest.air, -40, 60, -50, 130, 170, 50);
        TravelTrial t = new TravelTrial(new TravelCompareTest.MadeUp(PIT), snap, new BlockPos(0, 100, 0), new BlockPos(100, 80, 4),
                TravelCompareTest.OWNER, 8);
        PathResult r = TravelPlanner.plan(snap, t.from, t.goal(), t.now(), () -> false, System.nanoTime());
        assertEquals(PathResult.Status.FOUND, r.status(), r.reason());
        assertTrue(TravelClock.turningBack(r.nodes()) < TravelClock.TURN_BACK / 2, "to and fro: " + r.nodes());
    }

    @Test
    void turningBackCostsAndABendDoesNot() {
        assertEquals(0, TravelClock.turnBack(1, 0, 1, 1), 1e-9);
        assertEquals(TravelClock.TURN_BACK, TravelClock.turnBack(1, 0, -1, 0), 1e-9);
    }

    /** Turning the camera takes longer than the fall onto the floor: the next click goes from the floor, not from inside it. */
    @Test
    void aFallEndsOnTheFloor() {
        TravelCompareTest.MadeUp world = new TravelCompareTest.MadeUp((x, y, z) -> y < 100);
        Vec3 at = PathExecutor.predict(world, new Vec3(0.5, 100.4, 0.5), new Vec3(0, -0.1, 0), 9);
        assertEquals(100, at.y, 1e-9);
        Vec3 high = PathExecutor.predict(world, new Vec3(0.5, 120, 0.5), new Vec3(0, -0.1, 0), 5);
        assertTrue(high.y < 119 && high.y > 117, "falls freely above it: " + high);
        Vec3 through = PathExecutor.predict(world, new Vec3(0.5, 104, 0.5), new Vec3(0, -3.5, 0), 3);
        assertEquals(100, through.y, 1e-9, "a fast one too");
    }
}
