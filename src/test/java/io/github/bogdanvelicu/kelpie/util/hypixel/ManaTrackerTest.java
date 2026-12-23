package io.github.bogdanvelicu.kelpie.util.hypixel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The action bar as Hypixel sent it on 2026-12-18 (font glyphs for the icons). */
class ManaTrackerTest {
    @AfterEach
    void forget() {
        ManaTracker.reset();
    }

    @Test
    void readsManaAndOverflowGlyphs() {
        ManaTracker.accept("\u00a763,470/3,095\ue010     \u00a7a989\ue008     \u00a7b656/656\ue003 \u00a73400\ue017"
                + "     \u00a74125/125\ue028      ");
        assertEquals(656, ManaTracker.mana());
        assertEquals(656, ManaTracker.max());
        assertEquals(400, ManaTracker.overflow());
        assertEquals(3470, ManaTracker.health());
        assertEquals(3095, ManaTracker.maxHealth());
    }

    @Test
    void noOverflowShownIsZero() {
        ManaTracker.accept("\u00a7b450/540\ue003     \u00a74125/125\ue028");
        assertEquals(450, ManaTracker.mana());
        assertEquals(0, ManaTracker.overflow());
    }

    @Test
    void overflowPaysWhenTheBarIsLow() {
        // 31 on the bar, 400 overflow, teleports cost about 22
        ManaTracker.accept("\u00a7b31/544\ue003 \u00a73400\ue017     \u00a74114/114\ue028");
        assertEquals(431, ManaTracker.spendable());
        org.junit.jupiter.api.Assertions.assertTrue(ManaTracker.canAfford(44, 0));
        org.junit.jupiter.api.Assertions.assertFalse(ManaTracker.canAfford(440, 0));
    }

    @Test
    void readsVitality() {
        ManaTracker.accept("\u00a7b450/540\ue003     \u00a7487/112\ue028");
        assertEquals(87, ManaTracker.vitality());
        assertEquals(112, ManaTracker.maxVitality());
    }
}
