package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Routes keep to the middle of a corridor ({@link PathSettings#wallPenalty}) and stay straight in the open. */
class CorridorTest {
    static BlockState AIR;
    static BlockState STONE;

    @BeforeAll
    static void boot() {
        Mc.boot();
        WalkSimTest.boot();
        AIR = Blocks.AIR.defaultBlockState();
        STONE = Blocks.STONE.defaultBlockState();
    }

    interface Open {
        boolean at(int x, int z);
    }

    /** Floor at y 99, walls everywhere {@code open} is false. */
    static BlockSnapshot halls(Open open) {
        return BlockSnapshot.of((x, y, z) -> y > 99 && open.at(x, z) ? AIR : STONE, -30, 90, -30, 40, 110, 40);
    }

    static List<PathNode> path(BlockSnapshot snap, BlockPos from, BlockPos to) {
        PathResult r = Pathfinder.search(snap, from, Goal.block(to), new PathSettings(), () -> false, System.nanoTime());
        assertEquals(PathResult.Status.FOUND, r.status());
        return r.nodes();
    }

    /** z of the straightened path at x. */
    static double zAt(List<PathNode> path, double x) {
        for (int i = 1; i < path.size(); i++) {
            Vec3 a = path.get(i - 1).center();
            Vec3 b = path.get(i).center();
            if (x >= Math.min(a.x, b.x) && x <= Math.max(a.x, b.x) && a.x != b.x) {
                return a.z + (b.z - a.z) * (x - a.x) / (b.x - a.x);
            }
        }
        throw new AssertionError("path does not cross x " + x + ": " + path);
    }

    @Test
    void walksDownTheMiddleFromOneWallToTheSameWall() {
        BlockSnapshot snap = halls((x, z) -> z >= 0 && z <= 6 && x >= 0 && x <= 30);
        List<PathNode> p = path(snap, new BlockPos(0, 100, 0), new BlockPos(30, 100, 0));
        assertEquals(3.5, zAt(p, 15.5), 1.01, "seven wide: the middle is 3.5, the wall 0: " + p);
    }

    @Test
    void roundsABendAwayFromItsInnerCorner() {
        // 5 wide along x, then 5 wide along z; the inner corner is the block (19, 5).
        BlockSnapshot snap = halls((x, z) -> x >= 0 && x <= 24 && z >= 0 && z <= 4 || x >= 20 && x <= 24 && z >= 0 && z <= 30);
        List<PathNode> p = path(snap, new BlockPos(2, 100, 2), new BlockPos(22, 100, 28));
        for (int i = 1; i < p.size(); i++) {
            Vec3 a = p.get(i - 1).center();
            Vec3 b = p.get(i).center();
            for (double t = 0; t <= 1; t += 0.02) {
                double d = Math.hypot(a.x + (b.x - a.x) * t - 20, a.z + (b.z - a.z) * t - 5);
                assertTrue(d > 1.0, "passes " + d + " from the corner: " + p);
            }
        }
    }

    @Test
    void goesThroughAOneWideTunnel() {
        BlockSnapshot snap = halls((x, z) -> z == 0 && x >= 0 && x <= 30);
        List<PathNode> p = path(snap, new BlockPos(0, 100, 0), new BlockPos(30, 100, 0));
        assertEquals(2, p.size(), "one straight line: " + p);
    }

    @Test
    void aBlockToStepUpOnIsNoWall() {
        BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> y <= 99 || y == 100 && z == 1 ? STONE : AIR, -30, 90, -30, 40, 110, 40);
        List<PathNode> p = path(snap, new BlockPos(0, 100, 0), new BlockPos(20, 100, 0));
        assertEquals(2, p.size(), "nothing to keep away from: " + p);
    }

    /** Past a corner whose way on is clipped by a block, the walker goes on along the path, not back to the corner. */
    @Test
    void neverTurnsBackToACornerLeftBehind() {
        WalkSimTest.SnapWorld w = WalkSimTest.world((x, y, z) -> x == 1 && z == 8 && y >= 100 && y <= 103 ? STONE : null);
        List<PathNode> p = List.of(new PathNode(0, 100, 0, PathNode.Move.START), new PathNode(3, 100, 2, PathNode.Move.WALK),
                new PathNode(3, 100, 16, PathNode.Move.WALK));
        // Beside the line to the last node, with the block in between.
        Vec3 pos = new Vec3(1.6, 100, 7.2);
        Vec3 aim = WalkSteer.lookAhead(w, p, 1, pos, PathSettings.STEP_HEIGHT);
        assertTrue(aim.z > pos.z, "aims back at " + aim);
    }
}
