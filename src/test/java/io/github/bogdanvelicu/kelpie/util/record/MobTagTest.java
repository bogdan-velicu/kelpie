package io.github.bogdanvelicu.kelpie.util.record;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class MobTagTest {
    @Test
    void readsLevelNameAndHealth() {
        assertEquals(new MobTag(23, "Goblin", 800, 800), MobTag.parse("[Lv23] Goblin 800/800❤"));
        assertEquals(new MobTag(67, "Automaton", 1200, 15000), MobTag.parse("[Lv67] \ue01a\ue021 Automaton 1,200/15,000❤"));
        assertEquals(new MobTag(100, "Zealot Bruiser", 0, 65000), MobTag.parse("[Lv100] Zealot Bruiser 0/65k\ue010"));
        assertEquals(new MobTag(200, "Ice Walker 2", 1_500_000, 2_000_000), MobTag.parse("[Lv200] Ice Walker 2 1.5M/2M❤"));
    }

    @Test
    void leavesOutEverythingElse() {
        for (String s : List.of("", "Emissary Ceanna", "[Lv100] Somebody's Rabbit", "[Lv5] Pig", "CLICK", "800/800❤")) {
            assertNull(MobTag.parse(s), s);
        }
    }

    @Test
    void knowsAMobThatIsAPlayers() {
        MobTag t = MobTag.parse("[Lv50] Somebody's Skeleton 100/100❤");
        assertTrue(t.belongsTo(List.of("Else", "Somebody")));
        assertFalse(t.belongsTo(List.of("Else")));
        assertFalse(MobTag.parse("[Lv23] Goblin 800/800❤").belongsTo(List.of("Gob")));
    }
}
