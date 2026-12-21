package io.github.bogdanvelicu.kelpie.util.hypixel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.Event;
import io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.Kind;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The Mining Event parsers on the game's own wording (formatting stripped): SkyHanni's boss bar and scoreboard test
 * lines and lines captured live.
 */
class MiningEventsTest {
    @Test
    void bossBarActiveAndPassive() {
        Event raffle = MiningEvents.parseBossBar("EVENT RAFFLE ACTIVE IN FAR RESERVE for 01:03");
        assertEquals(Kind.RAFFLE, raffle.kind());
        assertEquals("Far Reserve", raffle.zone());
        assertEquals(63, raffle.secondsLeft());
        Event gourmand = MiningEvents.parseBossBar("EVENT MITHRIL GOURMAND ACTIVE IN GOBLIN BURROWS for 09:41");
        assertEquals(Kind.MITHRIL_GOURMAND, gourmand.kind());
        assertEquals("Goblin Burrows", gourmand.zone());
        assertEquals("Divan's Gateway", MiningEvents.parseBossBar("EVENT GOBLIN RAID ACTIVE IN DIVAN'S GATEWAY for 04:59").zone());
        Event together = MiningEvents.parseBossBar("PASSIVE EVENT BETTER TOGETHER RUNNING FOR 06:34");
        assertEquals(Kind.BETTER_TOGETHER, together.kind());
        assertEquals("", together.zone());
        assertEquals(394, together.secondsLeft());
        assertEquals(Kind.DOUBLE_POWDER, MiningEvents.parseBossBar("PASSIVE EVENT 2X POWDER RUNNING FOR 14:59").kind());
        assertNull(MiningEvents.parseBossBar("Revenant Horror IV 20M/20M"));
        assertNull(MiningEvents.parseBossBar("EVENT SOMETHING NEW ACTIVE IN FAR RESERVE for 01:00"));
    }

    @Test
    void sidebarRaffle() {
        Event e = MiningEvents.parseSidebar(List.of("12/20/26 m123AB", " ", "Event: RAFFLE", "Zone: Far Reserve",
                "Find tickets on the", "ground and bring them", "to the raffle box", "Tickets: 8 (17.4%)", "Pool: 46"));
        assertEquals(Kind.RAFFLE, e.kind());
        assertEquals("Far Reserve", e.zone());
        assertEquals(8, e.personal());
        assertEquals("46", e.remaining());
        assertTrue(!e.thresholdMet());
    }

    @Test
    void sidebarGoblinRaidAndGourmand() {
        Event raid = MiningEvents.parseSidebar(List.of("Event: GOBLIN RAID", "Zone: Goblin Burrows", "Kill goblins!",
                "Your kills: 85 ☠ (+2)", "Remaining: 2 goblins"));
        assertEquals(Kind.GOBLIN_RAID, raid.kind());
        assertEquals(85, raid.personal());
        assertEquals("2", raid.remaining());
        assertTrue(raid.thresholdMet());
        Event gourmand = MiningEvents.parseSidebar(List.of("Event: MITHRIL GOURMAND 🎂", "Give Tasty Mithril to Don!",
                "Remaining: FULL", "Your Tasty Mithril: 1,070 (+70)"));
        assertEquals(Kind.MITHRIL_GOURMAND, gourmand.kind());
        assertEquals(1070, gourmand.personal());
        assertEquals("FULL", gourmand.remaining());
        assertNull(MiningEvents.parseSidebar(List.of("Dwarven Mines", "Purse: 1,234", "Mithril: 78,507")));
    }

    @Test
    void tabWidget() {
        Event e = MiningEvents.parseTab(List.of("Event:", "Mining Event: Raffle", "Ends in: 2m 30s", "Powders:"));
        assertEquals(Kind.RAFFLE, e.kind());
        assertEquals(150, e.secondsLeft());
        assertEquals(45, MiningEvents.parseTab(List.of("Mining Event: 2x Powder", "Ends in: 45s")).secondsLeft());
        assertEquals(-1, MiningEvents.parseTab(List.of("Mining Event: Goblin Raid")).secondsLeft());
        assertNull(MiningEvents.parseTab(List.of("Mining Event: Not announced", "Ends in: 5m")));
    }

    @Test
    void mergeTakesEachFieldFromWhereItIsShown() {
        Event boss = MiningEvents.parseBossBar("EVENT GOBLIN RAID ACTIVE IN GOBLIN BURROWS for 03:10");
        Event side = MiningEvents.parseSidebar(List.of("Event: GOBLIN RAID", "Your kills: 12 ☠", "Remaining: 300 goblins"));
        Event tab = MiningEvents.parseTab(List.of("Mining Event: Goblin Raid", "Ends in: 3m 11s"));
        Event m = MiningEvents.merge(boss, side, tab);
        assertEquals(Kind.GOBLIN_RAID, m.kind());
        assertEquals("Goblin Burrows", m.zone());
        assertEquals(190, m.secondsLeft());
        assertEquals(12, m.personal());
        assertEquals("300", m.remaining());
        assertEquals("boss bar, sidebar, tab list", m.source());
        Event noBoss = MiningEvents.merge(null, side, tab);
        assertEquals(191, noBoss.secondsLeft());
        assertNull(MiningEvents.merge(null, null, null));
    }

    @Test
    void chatLines() {
        assertTrue(MiningEvents.CHAT_ANNOUNCE.matcher("⚑ The Mithril Gourmand event starts in 20 seconds!").matches());
        assertTrue(MiningEvents.CHAT_ANNOUNCE.matcher("The Goblin Raid event starts in 20 seconds!").matches());
        // live: one message of two lines, the second the Garry teleport link
        String live = HypixelUtil.strip(" §6\u2691 §eThe §6Raffle §eevent starts in §a20 §eseconds!\n §aClick here §eto teleport to §bGarry §eand prepare!");
        var raffle = MiningEvents.CHAT_ANNOUNCE.matcher(live.split("\n")[0].trim());
        assertTrue(raffle.matches());
        assertEquals(Kind.RAFFLE, Kind.named(raffle.group(1)));
        var started = MiningEvents.CHAT_BANNER.matcher("BETTER TOGETHER STARTED!");
        assertTrue(started.matches());
        assertEquals(Kind.BETTER_TOGETHER, Kind.named(started.group(1)));
        var ended = MiningEvents.CHAT_BANNER.matcher("MITHRIL GOURMAND ENDED!");
        assertTrue(ended.matches());
        assertEquals("ENDED", ended.group(2));
        var other = MiningEvents.CHAT_BANNER.matcher("SLAYER QUEST STARTED!");
        assertTrue(other.matches());
        assertNull(Kind.named(other.group(1)));
    }

    @Test
    void fallenStarZone() {
        MiningEvents.onChat("✯ A Fallen Star has crashed at  Cliffside Veins! Nearby ore and Powder drops are amplified!");
        assertEquals("Cliffside Veins", MiningEvents.fallenStar());
        MiningEvents.onChat("✯ A Fallen Star has crashed at  Great Ice Wall! Nearby ore and Powder drops are amplified!");
        assertEquals("Great Ice Wall", MiningEvents.fallenStar());
        assertEquals(new net.minecraft.core.BlockPos(0, 128, 166),
                io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenAreas.zonePoint(MiningEvents.fallenStar()));
        assertEquals(new net.minecraft.core.BlockPos(40, 128, 40),
                io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenAreas.zonePoint("Cliffside Veins"));
    }
}
