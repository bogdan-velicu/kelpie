package io.github.bogdanvelicu.kelpie.modules.mining;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColdResetTest {
    private static final String CAMPFIRE = "The warmth of the campfire reduced your ❄ Cold to 0!";
    private int warps;
    private final ColdReset reset = new ColdReset(() -> warps++);

    private ColdReset.Status ticks(int n) {
        ColdReset.Status s = ColdReset.Status.WAITING;
        for (int i = 0; i < n && s == ColdReset.Status.WAITING; i++) {
            s = reset.tick();
        }
        return s;
    }

    @Test
    void endsWithTheCampfireLine() {
        reset.start();
        assertEquals(1, warps);
        reset.onChat("Warping...");
        assertEquals(ColdReset.Status.WAITING, ticks(20));
        reset.onChat(CAMPFIRE);
        assertEquals(ColdReset.Status.WARM, reset.tick());
        assertFalse(reset.running());
    }

    @Test
    void warpsAgainThenGivesUp() {
        reset.start();
        assertEquals(ColdReset.Status.WAITING, ticks(ColdReset.TRY_TICKS * ColdReset.TRIES - 1));
        assertEquals(ColdReset.TRIES, warps);
        assertTrue(reset.running());
        assertEquals(ColdReset.Status.FAILED, reset.tick());
        assertFalse(reset.running());
        assertEquals(ColdReset.TRIES, warps);
    }

    @Test
    void aCampfireLineFromBeforeDoesNotCount() {
        reset.onChat(CAMPFIRE);
        reset.start();
        assertEquals(ColdReset.Status.WAITING, reset.tick());
    }
}
