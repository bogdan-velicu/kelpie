package io.github.bogdanvelicu.kelpie.modules.slayer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FinishTest {
    @Test
    void aMobBegunIsFinishedAfterItTeleports() {
        assertTrue(Finish.goesOn(true, false, false, true, 18, 20));
        assertFalse(Finish.goesOn(false, false, false, true, 18, 20), "not hit yet: a nearer one may be better");
        assertFalse(Finish.goesOn(true, false, false, true, 30, 20), "too far off");
    }

    @Test
    void theOwnMinibossIsFollowedWhereverItGoes() {
        assertTrue(Finish.goesOn(true, true, false, true, 35, 38));
        assertFalse(Finish.goesOn(true, true, false, true, 35, EndermanFarm.RADIUS + 1), "but not out of the farm");
    }

    @Test
    void theOwnMinibossComesBeforeAMobThatGotAway() {
        assertTrue(Finish.goesOn(true, false, true, false, 3, 10), "the one in front dies first");
        assertFalse(Finish.goesOn(true, false, true, true, 12, 10));
    }
}
