package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.util.hypixel.NpcPlace.Keep;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkyblockIslandTest {
    @Test
    void areaNames() {
        assertEquals(SkyblockIsland.DWARVEN_MINES, SkyblockIsland.of("Dwarven Mines"));
        assertEquals(SkyblockIsland.RIFT, SkyblockIsland.of("The Rift"));
        assertEquals(SkyblockIsland.RIFT, SkyblockIsland.of("Rift"));
        assertEquals(SkyblockIsland.GARDEN, SkyblockIsland.of("Garden"));
        assertEquals(SkyblockIsland.THE_END, SkyblockIsland.of("the end"));
        assertNull(SkyblockIsland.of(""));
        assertNull(SkyblockIsland.of("Somewhere New"));
    }

    @Test
    void everyIslandOfTheShippedListIsKnown() {
        for (NpcSpot s : NpcDirectory.shipped()) {
            SkyblockIsland i = SkyblockIsland.byId(s.island());
            assertNotNull(i, "no area name for " + s);
            assertEquals(i, SkyblockIsland.of(i.label()), "its own name is one the mod reads: " + i);
        }
    }

    private static NpcPlace place(String area, String subArea, String title) {
        return NpcPlace.of(area, false, subArea, title, "");
    }

    @Test
    void theSafariHasTwoNames() {
        assertEquals(SkyblockIsland.SAFARI, SkyblockIsland.of("Critter Safari"));
        assertEquals(SkyblockIsland.SAFARI, SkyblockIsland.of("Safari"));
    }

    @Test
    void yourIslandIsNotTheOneYouVisit() {
        NpcPlace mine = place("Private Island", "Your Island", "SKYBLOCK CO-OP");
        assertEquals(Keep.SAVED, mine.keep());
        assertEquals("private_island", mine.island());
        for (NpcPlace visit : new NpcPlace[] {place("Private Island", "Your Island", "SKYBLOCK GUEST"),
                place("Private Island", "SomePlayer's Island", "SKYBLOCK"), place("Private Island", "", "SKYBLOCK")}) {
            assertEquals(Keep.NOTHING, visit.keep());
            assertEquals("", visit.island(), "nothing known there is offered: " + visit);
            assertTrue(visit.personal());
        }
        assertEquals("garden", place("Garden", "Plot - 3", "SKYBLOCK").island());
        assertEquals(Keep.LOBBY, place("Garden", "Plot - 3", "SKYBLOCK").keep(), "visitors come and go");
        assertEquals(Keep.NOTHING, place("Garden", "Plot - 3", "SKYBLOCK GUEST").keep());
        assertFalse(place("Hub", "Village", "SKYBLOCK").personal());
    }

    @Test
    void withoutASidebarTitleNoIslandIsYourOwn() {
        assertEquals(Keep.NOTHING, place("Garden", "Plot - 3", "").keep());
        assertEquals(Keep.NOTHING, place("Private Island", "Your Island", " ").keep());
        assertEquals(Keep.SAVED, place("Hub", "Village", "").keep(), "the Hub is the same for everybody");
    }

    @Test
    void eachProfileHasItsOwnIsland() {
        NpcPlace banana = NpcPlace.of("Private Island", false, "Your Island", "SKYBLOCK", "Banana");
        assertEquals("private_island@banana", banana.island());
        assertEquals("your island", NpcPlace.label(banana.island()));
        assertEquals(SkyblockIsland.PRIVATE_ISLAND, SkyblockIsland.byId(banana.island()));
        assertEquals("hub", NpcPlace.of("Hub", false, "Village", "SKYBLOCK", "Banana").island());
        assertTrue(NpcPlace.isCurrent("private_island@banana", "Banana"));
        assertFalse(NpcPlace.isCurrent("private_island@apple", "Banana"));
        assertFalse(NpcPlace.isCurrent("private_island", "Banana"));
        assertTrue(NpcPlace.isCurrent("private_island", ""));
        assertTrue(NpcPlace.isCurrent("hub", "Banana"));
    }

    @Test
    void placesThatDifferPerLobbyAreNotSaved() {
        assertEquals(Keep.LOBBY, place("Crystal Hollows", "Jungle", "").keep());
        assertEquals(Keep.NOTHING, place("Catacombs", "", "").keep());
        assertEquals(Keep.NOTHING, place("Mineshaft", "", "").keep());
        assertEquals(Keep.NOTHING, place("", "", "").keep());
        assertEquals(Keep.SAVED, place("Hub", "Village", "").keep());
        assertEquals("somewhere new", place("Somewhere New", "", "").island());
    }

    @Test
    void nothingIsSavedInAnyDungeon() {
        assertEquals(Keep.NOTHING, NpcPlace.of("Some New Dungeon", true, "", "SKYBLOCK", "").keep());
    }
}
