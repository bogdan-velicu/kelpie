package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The place a waypoint saved on a block's edge means ({@link Footing}). The world: a floor whose top is y 64. */
class FootingTest {
    private final EngageTest.Burrow world = new EngageTest.Burrow();

    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    @Test
    void aPlaceToStandStaysAsItIs() {
        assertEquals(new BlockPos(5, 64, 5), Footing.near(world, new BlockPos(5, 64, 5)));
    }

    @Test
    void besideALedgeItIsTheLedge() {
        // Saved as 122,135,50 with the block stood on at 122,134,49, two above the floor.
        world.extra.put(new BlockPos(5, 65, 4), Blocks.STONE.defaultBlockState());
        assertEquals(new BlockPos(5, 66, 4), Footing.near(world, new BlockPos(5, 66, 5)));
        assertEquals(new BlockPos(5, 66, 4), Footing.near(world, new BlockPos(6, 66, 5)), "at its corner");
    }

    @Test
    void betweenTwoLedgesItIsTheOneStoodOn() {
        world.extra.put(new BlockPos(4, 65, 5), Blocks.STONE.defaultBlockState());
        world.extra.put(new BlockPos(6, 65, 5), Blocks.STONE.defaultBlockState());
        BlockPos gap = new BlockPos(5, 66, 5);
        assertEquals(new BlockPos(4, 66, 5), Footing.near(world, gap, new Vec3(5.2, 66, 5.5)));
        assertEquals(new BlockPos(6, 66, 5), Footing.near(world, gap, new Vec3(5.8, 66, 5.5)));
    }

    @Test
    void inTheOpenAirNothingIsMadeUp() {
        assertEquals(new BlockPos(5, 80, 5), Footing.near(world, new BlockPos(5, 80, 5)));
    }
}
