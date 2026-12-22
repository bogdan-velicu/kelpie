package io.github.bogdanvelicu.kelpie.util.path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RoamPointsTest {
    static final BlockPos HOME = new BlockPos(0, 100, 0);

    @BeforeAll
    static void boot() {
        WalkSimTest.boot();
    }

    @Test
    void coversTheGroundThatCanBeWalked() {
        var stone = Blocks.STONE.defaultBlockState();
        // Two rooms with a doorway at z 0; past x 20 is walled off.
        BlockSnapshot snap = WalkSimTest.world((x, y, z) -> y < 104
                && (x == 10 && z != 0 || x == 20 || x == -10 || Math.abs(z) == 15) ? stone : null).snap();
        RoamPoints r = RoamPoints.find(snap, HOME, 25, new PathSettings());
        assertEquals(HOME, r.points().get(0));
        for (int x = -9; x < 20; x++) {
            for (int z = -14; z < 15; z++) {
                if (x == 10) {
                    continue;
                }
                BlockPos cell = new BlockPos(x, 100, z);
                assertTrue(r.points().stream().anyMatch(p -> p.distSqr(cell) < 81), "nothing near " + cell + ": " + r.points());
            }
        }
        assertTrue(r.points().stream().allMatch(p -> p.getX() > -10 && p.getX() < 20 && Math.abs(p.getZ()) < 15),
                "outside the walls: " + r.points());
    }

    @Test
    void aWayWithoutReturnIsLeftOut() {
        var air = Blocks.AIR.defaultBlockState();
        // A pit three deep from x 8 on: one can drop in, not climb out.
        BlockSnapshot.Lookup l = (x, y, z) -> y <= (x >= 8 ? 96 : 99) ? Blocks.STONE.defaultBlockState() : air;
        RoamPoints r = RoamPoints.find(BlockSnapshot.of(l, -30, 90, -30, 30, 120, 30), HOME, 25, new PathSettings());
        assertTrue(r.points().size() > 3);
        assertTrue(r.points().stream().allMatch(p -> p.getX() < 8), "points in the pit: " + r.points());
    }
}
