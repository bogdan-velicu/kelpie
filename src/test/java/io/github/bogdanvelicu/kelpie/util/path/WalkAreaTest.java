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

    @Test
    void aMobHoppingOrStandingOnABlockCounts() {
        WalkArea.Reach r = twoFloors().reachNow(HOME, 30);
        assertTrue(r.to(5.5, 101.2, 0.5) < 14);
    }
}
