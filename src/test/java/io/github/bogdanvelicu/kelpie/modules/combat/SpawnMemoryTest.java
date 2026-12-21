package io.github.bogdanvelicu.kelpie.modules.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class SpawnMemoryTest {
    @Test
    void nearbySightingsAreOneSpot() {
        SpawnMemory m = new SpawnMemory();
        m.seen(0, 0, 0, 0);
        m.seen(3, 0, 0, 500);
        m.seen(20, 0, 0, 500);
        assertEquals(2, m.size());
    }

    @Test
    void respawnTimeIsLearned() {
        SpawnMemory m = new SpawnMemory();
        assertEquals(SpawnMemory.DEFAULT_RESPAWN_MS, m.respawnMs());
        long[] gaps = {90_000, 100_000, 130_000};
        for (int i = 0; i < gaps.length; i++) {
            double x = i * 20;
            m.died(x, 0, 0, 0);
            m.seen(x, 0, 0, 3_000); // another mob close by, not the respawn
            m.seen(x, 0, 0, gaps[i]);
        }
        assertEquals(100_000, m.respawnMs());
    }

    @Test
    void goesWhereTheMobIsBackSoonest() {
        SpawnMemory m = new SpawnMemory();
        m.seen(10, 0, 0, 0);
        m.died(10, 0, 0, 100_000); // near, back at 210 s
        m.seen(60, 0, 0, 0);
        m.died(60, 0, 0, 20_000);  // far, back at 130 s
        long now = 120_000;
        SpawnMemory.Spot next = m.next(0, 0, 0, now);
        assertEquals(60, next.x); // 11 s to walk there, it's back by then; the near one needs 90 s more
        assertEquals(0, m.secondsUntil(m.next(60, 0, 0, 140_000), 140_000), 1e-9);
    }

    @Test
    void aSpotWithAMobNowIsLeftToTheFight() {
        SpawnMemory m = new SpawnMemory();
        m.seen(10, 0, 0, 1_000);
        assertNull(m.next(0, 0, 0, 1_500));
        SpawnMemory.Spot s = m.next(0, 0, 0, 10_000); // not seen for a while: worth a look
        assertSame(s, m.next(0, 0, 0, 10_000));
        assertEquals(10, s.x);
    }
}
