package io.github.bogdanvelicu.kelpie.util.hypixel;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChestLockTest {
    private final ChestLock lock = new ChestLock(new BlockPos(551, 116, 434), 1_000);

    @Test
    void particlesShowTheSpotAndItsSide() {
        assertNull(lock.spot());
        assertNull(lock.side());
        assertTrue(lock.particle(550.95, 116.5, 434.3, 1_100), "first spot");
        assertFalse(lock.particle(550.95, 116.52, 434.32, 1_150), "the same spot, scattered");
        assertEquals(116.51, lock.spot().y, 0.011);
        assertArrayEquals(new int[] {-1, 0}, lock.side());
        assertTrue(lock.particle(551.6, 116.4, 435.05, 1_200), "moved to the south side");
        assertArrayEquals(new int[] {0, 1}, lock.side());
    }

    @Test
    void ignoresParticlesOfSomethingElse() {
        assertFalse(lock.particle(553, 116.5, 434.5, 1_100));
        assertNull(lock.spot());
        assertEquals(300, lock.silent(1_300));
    }

    @Test
    void countsLocksAndStartsOver() {
        lock.particle(550.95, 116.5, 434.3, 1_100);
        lock.picked(2_000);
        assertNull(lock.spot(), "the old spot is no use after a lock is picked");
        assertTrue(lock.particle(550.95, 116.5, 434.3, 2_050), "the next one may be in the same place");
        lock.picked(3_000);
        assertEquals(2, lock.picked());
        lock.restarted(3_500);
        assertEquals(0, lock.picked());
        assertEquals(1, lock.restarts());
        assertEquals(500, lock.idle(4_000));
    }
}
