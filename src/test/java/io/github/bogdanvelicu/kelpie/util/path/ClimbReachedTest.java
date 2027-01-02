package io.github.bogdanvelicu.kelpie.util.path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** When a climb counts as made ({@link WalkSteer#reached}). */
class ClimbReachedTest {
    private static WalkSteer.Body at(double x, double y, double z, boolean ground, double vy) {
        return new WalkSteer.Body(new Vec3(x, y, z), new Vec3(0, vy, 0), 0, ground, false, false);
    }

    @Test
    void landingHigherOverTheLedgeIsTheClimbMade() {
        // A ledge planned at 132, the arc landed at 134 on the corner of the block beside it
        PathNode ledge = new PathNode(24, 132, 31, PathNode.Move.ASCEND);
        assertTrue(WalkSteer.reached(at(24.06, 134.0, 31.5, true, 0), ledge, false));
        assertTrue(WalkSteer.reached(at(24.5, 132.0, 31.5, true, 0), ledge, false));
    }

    @Test
    void standingOneUpOnTheRimBesideTheEndIsNotTheEnd() {
        PathNode end = new PathNode(436, 81, 582, PathNode.Move.WALK);
        assertFalse(WalkSteer.reached(at(436.72, 82.0, 582.82, true, 0), end, true));
        assertTrue(WalkSteer.reached(at(436.6, 81.0, 582.6, true, 0), end, true));
        assertTrue(WalkSteer.reached(at(436.6, 81.5, 582.6, true, 0), end, true), "on a slab");
    }

    @Test
    void stillRisingAboveItIsNot() {
        PathNode ledge = new PathNode(24, 132, 31, PathNode.Move.ASCEND);
        assertFalse(WalkSteer.reached(at(24.5, 134.0, 31.5, false, 0.3), ledge, false));
        // a flat node far below where the player stands is not reached either
        assertFalse(WalkSteer.reached(at(24.5, 134.0, 31.5, true, 0), new PathNode(24, 132, 31, PathNode.Move.WALK), false));
    }
}
