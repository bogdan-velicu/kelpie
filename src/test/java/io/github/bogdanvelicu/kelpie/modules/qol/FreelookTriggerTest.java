package io.github.bogdanvelicu.kelpie.modules.qol;

import static io.github.bogdanvelicu.kelpie.modules.qol.FreelookTrigger.Decision.MODULE_OFF;
import static io.github.bogdanvelicu.kelpie.modules.qol.FreelookTrigger.Decision.NO_VIEW;
import static io.github.bogdanvelicu.kelpie.modules.qol.FreelookTrigger.Decision.VIEW;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** When Free Look is active in Toggle and Hold mode. */
class FreelookTriggerTest {
    private static final boolean TOGGLE = false, HOLD = true;

    private final FreelookTrigger trigger = new FreelookTrigger();

    @Test
    void toggleShowsTheViewUntilTheExtraKeyIsPressed() {
        assertEquals(VIEW, trigger.tick(TOGGLE, false, false, false));
        assertEquals(VIEW, trigger.tick(TOGGLE, false, false, false));
        assertEquals(MODULE_OFF, trigger.tick(TOGGLE, true, true, false));
    }

    @Test
    void toggleIgnoresAKeyStillHeldFromBefore() {
        assertEquals(VIEW, trigger.tick(TOGGLE, true, false, false));
    }

    @Test
    void toggleEndsWithThePerspectiveKey() {
        assertEquals(MODULE_OFF, trigger.tick(TOGGLE, false, false, true));
    }

    @Test
    void holdShowsTheViewOnlyWhileTheKeyIsHeld() {
        assertEquals(NO_VIEW, trigger.tick(HOLD, false, false, false));
        assertEquals(VIEW, trigger.tick(HOLD, true, true, false));
        assertEquals(VIEW, trigger.tick(HOLD, true, false, false));
        assertEquals(NO_VIEW, trigger.tick(HOLD, false, false, false));
    }

    @Test
    void holdEndedByThePerspectiveKeyWaitsForANewPress() {
        assertEquals(VIEW, trigger.tick(HOLD, true, true, false));
        assertEquals(NO_VIEW, trigger.tick(HOLD, true, false, true));
        assertEquals(NO_VIEW, trigger.tick(HOLD, true, false, false));
        assertEquals(NO_VIEW, trigger.tick(HOLD, false, false, false));
        assertEquals(VIEW, trigger.tick(HOLD, true, true, false));
    }

    @Test
    void changingTheModeAppliesAtOnce() {
        assertEquals(VIEW, trigger.tick(TOGGLE, false, false, false));
        assertEquals(NO_VIEW, trigger.tick(HOLD, false, false, false));
        assertEquals(VIEW, trigger.tick(TOGGLE, false, false, false));
        assertEquals(VIEW, trigger.tick(HOLD, true, false, false));
        assertEquals(VIEW, trigger.tick(TOGGLE, true, false, false));
    }
}
