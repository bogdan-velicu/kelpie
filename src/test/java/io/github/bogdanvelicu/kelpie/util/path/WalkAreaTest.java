package io.github.bogdanvelicu.kelpie.util.path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WalkAreaTest {
    static final BlockPos HOME = new BlockPos(0, 100, 0);

    @BeforeAll
    static void boot() {
        WalkSimTest.boot();
    }

    /** Two floors 10 apart; one gets from one to the other only off the upper one's far edge, at x 12. */
    private static WalkArea twoFloors() {
        var stone = Blocks.STONE.defaultBlockState();
        var air = Blocks.AIR.defaultBlockState();
        BlockSnapshot.Lookup l = (x, y, z) -> y == 99 && x <= 12 || y <= 89 ? stone : air;
        return new WalkArea(BlockSnapshot.of(l, -30, 80, -30, 30, 120, 30), new PathSettings(), HOME, 25);
    }

    @Test
    void theFloorBelowIsAsFarAsTheWayDown() {
        WalkArea.Reach r = twoFloors().reachNow(HOME, 60);
        double sameFloor = r.to(8.5, 100, 0.5);
        double rightBelow = r.to(0.5, 90, 0.5);
        assertTrue(sameFloor < 14, "same floor, 8 away: " + sameFloor);
        assertTrue(rightBelow > 20, "right below: " + rightBelow);
        assertTrue(sameFloor < rightBelow);
    }

    @Test
    void besideAnythingFurtherThanMeasuredThereIsNoWay() {
        WalkArea.Reach r = twoFloors().reachNow(HOME, 10);
        assertEquals(Double.POSITIVE_INFINITY, r.to(0.5, 90, 0.5));
        assertEquals(Double.POSITIVE_INFINITY, r.to(-25.5, 100, 0.5));
    }

    /** A ledge 6 below the floor's edge with nothing else around it: one drops onto it and never gets off again. */
    @Test
    void whereNothingLeadsOutAgainThereIsNoWay() {
        var stone = Blocks.STONE.defaultBlockState();
        var air = Blocks.AIR.defaultBlockState();
        BlockSnapshot.Lookup l = (x, y, z) -> y == 99 && x <= 12 || y == 93 && (x == 13 || x == 14) && Math.abs(z) <= 1 ? stone : air;
        PathSettings s = new PathSettings().maxFall(9);
        WalkArea a = new WalkArea(BlockSnapshot.of(l, -30, 80, -30, 30, 120, 30), s, HOME, 25);
        WalkArea.Reach r = a.reachNow(HOME, 60);
        assertTrue(r.to(12.5, 100, 0.5) < 20);
        assertEquals(Double.POSITIVE_INFINITY, r.to(14.5, 94, 0.5));
        assertTrue(a.reachNow(new BlockPos(13, 94, 0), 60).to(14.5, 94, 1.5) < 5, "one who is there already gets around on it");
    }

    @Test
    void aFenceIsNotWhereThePlayerStands() {
        var level = new net.minecraft.world.level.BlockGetter() {
            public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos p) {
                return null;
            }

            public net.minecraft.world.level.block.state.BlockState getBlockState(BlockPos p) {
                return p.getY() == 99 ? Blocks.STONE.defaultBlockState() : p.getX() == 0 && p.getY() == 100 ? Blocks.SPRUCE_FENCE.defaultBlockState()
                        : Blocks.AIR.defaultBlockState();
            }

            public net.minecraft.world.level.material.FluidState getFluidState(BlockPos p) {
                return getBlockState(p).getFluidState();
            }

            public int getHeight() {
                return 384;
            }

            public int getMinY() {
                return -64;
            }
        };
        assertEquals(new BlockPos(1, 100, 0), Pathfinder.beside(level, HOME, new net.minecraft.world.phys.Vec3(0.93, 100, 0.3)));
        assertEquals(new BlockPos(2, 100, 0), Pathfinder.beside(level, new BlockPos(2, 100, 0), new net.minecraft.world.phys.Vec3(2.1, 100, 0.3)));
    }

    @Test
    void aMobHoppingOrStandingOnABlockCounts() {
        WalkArea.Reach r = twoFloors().reachNow(HOME, 30);
        assertTrue(r.to(5.5, 101.2, 0.5) < 14);
    }
}
