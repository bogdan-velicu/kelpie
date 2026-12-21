package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A* on made-up worlds: no game, milliseconds per case. */
class PathfinderTest {
    static BlockState AIR;
    static BlockState STONE;

    @BeforeAll
    static void boot() {
        Mc.boot();
        AIR = Blocks.AIR.defaultBlockState();
        STONE = Blocks.STONE.defaultBlockState();
    }

    /** Stone floor at y 99 over x, z in -30..30; {@code wall} adds stone where it returns true. */
    static BlockSnapshot floor(BlockSnapshot.Lookup wall) {
        return BlockSnapshot.of((x, y, z) -> y <= 99 ? STONE : wall.at(x, y, z) != null ? STONE : AIR,
                -30, 90, -30, 30, 120, 30);
    }

    static PathResult find(BlockSnapshot snap, BlockPos from, BlockPos to) {
        return Pathfinder.search(snap, from, Goal.block(to), new PathSettings(), () -> false, System.nanoTime());
    }

    @Test
    void walksStraightAcrossOpenFloor() {
        PathResult r = find(floor((x, y, z) -> null), new BlockPos(0, 100, 0), new BlockPos(12, 100, 0));
        assertEquals(PathResult.Status.FOUND, r.status());
        for (PathNode n : r.nodes()) {
            assertEquals(0, n.pos().getZ(), "an open floor is crossed in a straight line: " + r.nodes());
        }
    }

    @Test
    void goesAroundAWallTooHighToJump() {
        BlockSnapshot snap = floor((x, y, z) -> x == 5 && z >= -4 && z <= 4 && y <= 103 ? STONE : null);
        PathResult r = find(snap, new BlockPos(0, 100, 0), new BlockPos(10, 100, 0));
        assertEquals(PathResult.Status.FOUND, r.status());
        boolean around = r.nodes().stream().anyMatch(n -> Math.abs(n.pos().getZ()) >= 5);
        assertTrue(around, "the path should go round the wall's end: " + r.nodes());
        for (PathNode n : r.nodes()) {
            assertTrue(!(n.pos().getX() == 5 && Math.abs(n.pos().getZ()) <= 4), "path through the wall: " + n.pos());
        }
    }

    @Test
    void climbsAOneBlockStep() {
        BlockSnapshot snap = floor((x, y, z) -> x >= 5 && y == 100 ? STONE : null);
        PathResult r = find(snap, new BlockPos(0, 100, 0), new BlockPos(10, 101, 0));
        assertEquals(PathResult.Status.FOUND, r.status());
        assertTrue(r.nodes().stream().anyMatch(n -> n.move() == PathNode.Move.ASCEND), "expected a jump up: " + r.nodes());
    }

    /**
     * A Jump Boost climb of two onto a ledge, under a ceiling four blocks over the take-off.
     * The jump tops out 0.2 above the ledge and the player falls back every time: not planned. One block higher it is.
     */
    @Test
    void aJumpBoostClimbNeedsRoomForTheArc() {
        for (int ceiling : new int[] {104, 105}) {
            // ledge: stone at z <= -1 up to y 101 (feet on it at 102); ceiling over the take-off column z = 0
            final int c = ceiling;
            BlockSnapshot snap = floor((x, y, z) -> z <= -1 && y <= 101 ? STONE
                    : z >= 0 && y == c ? STONE : z >= 2 ? STONE : null);
            PathResult r = Pathfinder.search(snap, new BlockPos(0, 100, 0), Goal.block(new BlockPos(0, 102, -1)),
                    new PathSettings().maxJump(4), () -> false, System.nanoTime());
            boolean straightUp = r.status() == PathResult.Status.FOUND && r.nodes().size() == 2
                    && r.nodes().get(1).move() == PathNode.Move.ASCEND;
            if (ceiling == 104) {
                assertTrue(!straightUp, "climbed 2 under a ceiling at +4: " + r.nodes());
            } else {
                assertTrue(straightUp, "a ceiling at +5 leaves room: " + r.status() + " " + r.nodes());
            }
        }
    }
}
