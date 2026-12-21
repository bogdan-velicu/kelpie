package io.github.bogdanvelicu.kelpie.util.hypixel;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class AreaRulesTest {
    @AfterEach
    void clear() {
        HypixelUtil.overrideSidebarForTest(null);
    }

    @Test
    void jungleTempleTurnsAbilitiesAndJumpBoostOff() {
        HypixelUtil.overrideSidebarForTest(List.of("Crystal Hollows", " ⏣ Jungle Temple", "Mithril Powder: 1,000"));
        assertFalse(AreaRules.abilitiesWork());
        assertFalse(AreaRules.jumpBoostWorks());
    }

    @Test
    void elsewhereTheyWork() {
        HypixelUtil.overrideSidebarForTest(List.of("Crystal Hollows", " ⏣ Jungle", "Mithril Powder: 1,000"));
        assertTrue(AreaRules.abilitiesWork());
        assertTrue(AreaRules.jumpBoostWorks());
    }
}
