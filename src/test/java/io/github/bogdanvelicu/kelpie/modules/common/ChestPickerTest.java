package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.util.hypixel.ChestLock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From where a lock can be picked: in front of the side its particles are on. */
class ChestPickerTest {
    private static final BlockPos CHEST = new BlockPos(5, 64, 0);

    private static EngageTest.Burrow world() {
        Mc.boot();
        EngageTest.Burrow w = new EngageTest.Burrow();
        w.extra.put(CHEST, Blocks.CHEST.defaultBlockState());
        return w;
    }

    private static ChestLock lockWest() {
        ChestLock c = new ChestLock(CHEST, 0);
        c.particle(4.95, 64.4, 0.4, 1);
        return c;
    }

    @Test
    void theLockIsSeenFromItsOwnSideOnly() {
        EngageTest.Burrow w = world();
        ChestLock c = lockWest();
        assertTrue(ChestPicker.inView(w, new Vec3(2.5, 65.62, 0.5), c), "in front");
        assertFalse(ChestPicker.inView(w, new Vec3(8.5, 65.62, 0.5), c), "behind the chest");
        assertFalse(ChestPicker.inView(w, new Vec3(5.5, 65.62, 3.5), c), "along the side");
        assertFalse(ChestPicker.inView(w, new Vec3(0.5, 65.62, -6.5), c), "too far");
    }

    @Test
    void standsInFrontOfTheLockAndNotBehindAWall() {
        EngageTest.Burrow w = world();
        List<BlockPos> spots = ChestPicker.stands(w, lockWest(), Set.of(), new BlockPos(8, 64, 0));
        assertFalse(spots.isEmpty());
        assertTrue(spots.stream().allMatch(s -> s.getX() < 5), "all in front: " + spots);
        for (int z = -3; z <= 3; z++) {
            for (int y = 64; y <= 67; y++) {
                w.extra.put(new BlockPos(3, y, z), Blocks.STONE.defaultBlockState());
            }
        }
        assertTrue(ChestPicker.stands(w, lockWest(), Set.of(), new BlockPos(8, 64, 0)).stream()
                .allMatch(s -> s.getX() == 4), "only between the wall and the chest");
    }

    @Test
    void everyLockAndEverySideStartsANewRoundOfPlaces() {
        ChestLock c = new ChestLock(CHEST, 0);
        String none = ChestPicker.round(c);
        c.particle(4.95, 64.4, 0.4, 1);
        String west = ChestPicker.round(c);
        c.particle(4.95, 64.8, 0.7, 2);
        assertEquals(west, ChestPicker.round(c), "the same lock on the same side");
        c.particle(6.05, 64.4, 0.4, 3);
        String east = ChestPicker.round(c);
        c.picked(4);
        c.particle(4.95, 64.4, 0.4, 5);
        assertEquals(4, Set.of(none, west, east, ChestPicker.round(c)).size(), "west again, one lock later");
    }

    @Test
    void anyFreeSideWillDoBeforeTheLockShows() {
        assertTrue(ChestPicker.inView(world(), new Vec3(8.5, 65.62, 0.5), new ChestLock(CHEST, 0)));
    }
}
