package io.github.bogdanvelicu.kelpie.util.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class WalkChecksTest {
    @Test
    void backwardsFor20Ticks() {
        WalkChecks c = new WalkChecks();
        for (int i = 0; i < 19; i++) {
            assertNull(c.tick(true, 1));
        }
        assertEquals(WalkChecks.BACKWARDS, c.tick(true, 1));
        assertNull(c.tick(true, 1), "once per walk");
    }

    @Test
    void aGapResetsBackwards() {
        WalkChecks c = new WalkChecks();
        for (int i = 0; i < 15; i++) {
            c.tick(true, 1);
        }
        c.tick(false, 1);
        for (int i = 0; i < 15; i++) {
            assertNull(c.tick(true, 1));
        }
    }

    @Test
    void theSameLedgeThreeTimesIsALoop() {
        WalkChecks c = new WalkChecks();
        assertNull(c.tick(false, 10));
        assertNull(c.tick(false, 11));
        c.newPath();
        assertNull(c.tick(false, 10));
        c.newPath();
        assertEquals(WalkChecks.NODE_LOOP, c.tick(false, 10));
    }

    @Test
    void sevenReplansInAMinute() {
        WalkChecks c = new WalkChecks();
        for (int i = 0; i < 6; i++) {
            assertNull(c.replan(i * 5_000L));
        }
        assertEquals(WalkChecks.REPLAN_STORM, c.replan(35_000L));
    }

    @Test
    void sevenReplansSpreadOutAreFine() {
        WalkChecks c = new WalkChecks();
        for (int i = 0; i < 7; i++) {
            assertNull(c.replan(i * 11_000L));
        }
    }
}
