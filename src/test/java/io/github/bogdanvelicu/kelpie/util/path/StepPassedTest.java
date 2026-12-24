package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A step up whose corner was cut is behind the player: from a report where the walk ran up it two blocks to the side,
 * went on, and four blocks later turned back to it and away again every tick for three seconds.
 */
class StepPassedTest {
    private static final List<PathNode> PATH = List.of(
            new PathNode(4, 54, 0, PathNode.Move.START), new PathNode(1, 54, 1, PathNode.Move.WALK),
            new PathNode(0, 55, 1, PathNode.Move.STEP), new PathNode(-11, 55, 10, PathNode.Move.WALK));

    @BeforeAll
    static void boot() {
        CorridorTest.boot();
    }

    private static WalkSteer.Body at(double x, double y, double z, boolean ground) {
        return new WalkSteer.Body(new Vec3(x, y, z), new Vec3(-0.6, 0, 0.4), 55, ground, false, false);
    }

    @Test
    void aStepRunPastIsLeftBehind() {
        assertEquals(3, WalkSteer.advance(at(-4.15, 55, 5.75, true), PATH, 2));
    }

    @Test
    void aStepStillAheadOrInTheAirIsNot() {
        assertEquals(2, WalkSteer.advance(at(2.4, 54, 1.4, true), PATH, 2));
        assertEquals(2, WalkSteer.advance(at(-4.15, 55.3, 5.75, false), PATH, 2));
    }

    @Test
    void neverTurnsBackToTheStepWhateverStandsBesideTheWay() {
        // A ledge one block up from x 0 on, with pillars beside the line that block the straight view of the goal.
        Ledge world = new Ledge();
        WalkSteer steer = new WalkSteer();
        for (double x = -1; x > -5; x -= 0.25) {
            double z = 3.6 + (-1 - x) * 0.69;
            WalkSteer.Body b = at(x, 55, z, true);
            int index = WalkSteer.advance(b, PATH, 2);
            WalkSteer.Step s = steer.steer(b, world, PATH, index, true);
            assertTrue(s.forward(), "turned back at " + x + ", " + z + ": node " + index + ", " + s);
        }
    }

    private static final class Ledge implements BlockGetter {
        @Override
        public BlockState getBlockState(BlockPos p) {
            int x = p.getX(), y = p.getY(), z = p.getZ();
            boolean pillar = y < 58 && (x == -7 && z >= 8 || x == -6 && z <= 4);
            return y < 54 || y == 54 && x <= 0 || pillar ? CorridorTest.STONE : CorridorTest.AIR;
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinY() {
            return -64;
        }
    }
}
