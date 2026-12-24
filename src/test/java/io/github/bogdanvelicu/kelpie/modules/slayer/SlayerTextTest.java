package io.github.bogdanvelicu.kelpie.modules.slayer;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlayerTextTest {
    @Test
    void readsTheTagWithHealthAndWithHits() {
        assertEquals(new SlayerText.Tag(-1, 0.5), SlayerText.tag("[Lv655] Voidgloom Seraph IV 105M/210M❤"));
        assertEquals(new SlayerText.Tag(100, -1), SlayerText.tag("☠ Voidgloom Seraph IV 100 Hits"));
        assertEquals(new SlayerText.Tag(1, -1), SlayerText.tag("☠ Voidgloom Seraph IV 1 Hit"));
        assertEquals(0.5, SlayerText.tag("☠ Voidgloom Seraph III 25M❤").health(), 1e-6);
        assertEquals(new SlayerText.Tag(-1, -1), SlayerText.tag("☠ Voidgloom Seraph IV"));
    }

    @Test
    void readsTheTier() {
        assertEquals(1, SlayerText.tier("Voidgloom Seraph I"));
        assertEquals(2, SlayerText.tier("Voidgloom Seraph II"));
        assertEquals(3, SlayerText.tier("Voidgloom Seraph III 50M"));
        assertEquals(4, SlayerText.tier("The Voidgloom Seraph IV spawned!"));
        assertEquals(0, SlayerText.tier("Voidling Radical"));
    }

    @Test
    void readsWhoSpawnedIt() {
        assertEquals("Alice_1", SlayerText.owner("Spawned by: Alice_1"));
        assertEquals("Alice_1", SlayerText.owner("Spawned by: [MVP+] Alice_1"));
        assertEquals("Alice_1", SlayerText.owner("Alice_1's SLAYER BOSS"));
        assertNull(SlayerText.owner("03:59"));
    }

    @Test
    void followsAQuest() {
        SlayerQuest q = new SlayerQuest();
        assertEquals(SlayerQuest.Event.STARTED, q.chat("  SLAYER QUEST STARTED!"));
        q.chat("   » Slay 22,000 Combat XP worth of Endermen.");
        assertTrue(q.running());
        assertEquals("0 of 22,000", q.progress());
        assertEquals(SlayerQuest.Event.MINIBOSS, q.chat("MINIBOSS! A Voidling Radical spawned!"));
        assertEquals(SlayerQuest.Event.BOSS, q.chat("SLAYER BOSS! The Voidgloom Seraph IV spawned!"));
        assertTrue(q.bossUp());
        assertEquals(4, q.tier());
        assertEquals(SlayerQuest.Event.COMPLETE, q.chat("  SLAYER QUEST COMPLETE!"));
        assertFalse(q.running());
        assertEquals(SlayerQuest.Event.STARTED, q.chat("  SLAYER QUEST STARTED!"));
        assertTrue(q.running());
        assertEquals(SlayerQuest.Event.FAILED, q.chat("  SLAYER QUEST FAILED!"));
        assertFalse(q.running());
    }

    @Test
    void otherModsLinesSayNothing() {
        SlayerQuest q = new SlayerQuest();
        assertEquals(SlayerQuest.Event.NONE, q.chat("[Mod] Slayer boss soon!"));
        assertFalse(q.running());
    }

    @Test
    void readsTheSidebar() {
        SlayerQuest q = new SlayerQuest();
        q.begin(List.of("Slayer Quest", "Voidgloom Seraph II", "(2,416/6.6k) Combat"));
        assertTrue(q.running());
        assertEquals(2, q.tier());
        assertEquals("2,416 of 6,600", q.progress());
        q.sidebar(List.of("Void Sepulture"));
        assertTrue(q.running(), "a sidebar without the quest says nothing");
    }

    @Test
    void anotherSlayersQuestIsNone() {
        SlayerQuest q = new SlayerQuest();
        assertTrue(SlayerQuest.another(List.of("Slayer Quest", "Revenant Horror IV", "(100/2,400) Combat")));
        assertFalse(SlayerQuest.another(List.of("Void Sepulture")));
        assertFalse(SlayerQuest.another(List.of("Slayer Quest", "Voidgloom Seraph IV", "Boss slain!")));
        q.begin(List.of("Slayer Quest", "Voidgloom Seraph IV", "Boss slain!"));
        assertFalse(q.running(), "over, but not claimed");
        q.begin(List.of("Slayer Quest", "Revenant Horror IV", "(100/2,400) Combat"));
        assertFalse(q.running());
        q.chat("SLAYER QUEST STARTED!");
        q.chat("» Slay 2,400 Combat XP worth of Zombies.");
        assertFalse(q.running());
    }
}
