package io.github.bogdanvelicu.kelpie.util.path;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A new way that arrives while the player runs begins where they were when it was asked for: at a block a tick, several
 * blocks behind. From a report: a run to a take-off, where the camera came round to the point left behind.
 */
class JoinTest {
    private static final Vec3 AT = new Vec3(59.16, 200, -102.98);
    private static final List<PathNode> WAY = List.of(new PathNode(49, 200, -107, PathNode.Move.START),
            new PathNode(54, 200, -105, PathNode.Move.WALK), new PathNode(63, 200, -97, PathNode.Move.WALK),
            new PathNode(85, 194, -41, PathNode.Move.FLIGHT));

    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    private static WalkSimTest.SnapWorld floor() {
        return new WalkSimTest.SnapWorld((x, y, z) -> y < 200 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), null);
    }

    @Test
    void theCameraDoesNotTurnToWhatIsBehind() {
        // A block from the take-off and running past it, the camera at 15 degrees: it went on to 88, with the flight at -45.
        WalkSteer.Body b = new WalkSteer.Body(new Vec3(64.32, 200, -97.01), new Vec3(0.25, 0, 0.9), 15, true, false, false);
        assertEquals(1, WalkSteer.advance(b, WAY, 1), "without joining, it walks back to the point left behind");
        int index = WalkSteer.join(floor(), b, WAY, 0.6f);
        float to = new WalkSteer().stats(new MoveSim.Stats(0.45, 0)).steer(b, floor(), WAY, index, true).cameraYaw();
        assertEquals(15, to, 1, "the camera turns to " + to);
    }

    @Test
    void theWalkGoesOnAtTheFirstPointAhead() {
        WalkSteer.Body b = new WalkSteer.Body(AT, new Vec3(0.9, 0, 0.5), -56, true, false, false);
        assertEquals(2, WalkSteer.join(floor(), b, WAY, 0.6f));
        assertEquals(2, WalkSteer.ahead(AT, WAY, 1));
    }

    @Test
    void aPointAheadIsKept() {
        WalkSteer.Body b = new WalkSteer.Body(new Vec3(50, 200, -106.5), Vec3.ZERO, -56, true, false, false);
        assertEquals(1, WalkSteer.join(floor(), b, WAY, 0.6f));
    }

    @Test
    void aPointIsNotSkippedThroughAWall() {
        var wall = new WalkSimTest.SnapWorld((x, y, z) -> y < 200 || x == 61 ? Blocks.STONE.defaultBlockState()
                : Blocks.AIR.defaultBlockState(), null);
        WalkSteer.Body b = new WalkSteer.Body(AT, Vec3.ZERO, -56, true, false, false);
        assertEquals(1, WalkSteer.join(wall, b, WAY, 0.6f));
    }
}
