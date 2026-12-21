package io.github.bogdanvelicu.kelpie.util.hypixel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What was seen is kept, moved, forgotten and survives the disk. */
class NpcMemoryTest {
    private static NpcSpot jerry(double x) {
        return new NpcSpot("Jerry", "private_island", x, 100, 30);
    }

    @Test
    void theNewestPositionWins() {
        NpcMemory m = new NpcMemory();
        assertTrue(m.see(List.of(jerry(10))));
        assertFalse(m.see(List.of(jerry(10.4))), "a small shuffle is no news");
        assertTrue(m.see(List.of(jerry(15))));
        assertEquals(List.of(jerry(15)), m.all());
        assertTrue(m.see(List.of(new NpcSpot("Jerry", "hub", 1, 2, 3))));
        assertEquals(2, m.all().size(), "each island has its own");
    }

    @Test
    void twoSeenTogetherAreBothKept() {
        NpcMemory m = new NpcMemory();
        m.see(List.of(jerry(10), jerry(60)));
        assertEquals(2, m.all().size());
    }

    @Test
    void forgottenOnlyAfterStandingThereForAWhile() {
        NpcMemory m = new NpcMemory();
        m.see(List.of(jerry(10)));
        for (int i = 0; i < NpcMemory.MISSES - 1; i++) {
            assertEquals(List.of(), m.missing("private_island", 12, 100, 30, List.of()));
        }
        assertEquals(List.of(), m.missing("private_island", 12, 100, 30, List.of(jerry(10))), "his name is there: starts over");
        for (int i = 0; i < NpcMemory.MISSES - 1; i++) {
            assertEquals(List.of(), m.missing("private_island", 12, 100, 30, List.of()));
        }
        assertEquals(List.of(), m.missing("private_island", 90, 100, 30, List.of()), "too far off to tell");
        assertEquals(List.of(), m.missing("hub", 12, 100, 30, List.of()));
        for (int i = 0; i < NpcMemory.MISSES - 1; i++) {
            assertEquals(List.of(), m.missing("private_island", 12, 100, 30, List.of()));
        }
        assertEquals(List.of(jerry(10)), m.missing("private_island", 12, 100, 30, List.of()));
        assertEquals(List.of(), m.all());
    }

    @Test
    void savedAndLoaded(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("sub/npcs.json");
        NpcMemory m = new NpcMemory();
        m.see(List.of(jerry(10.5), new NpcSpot("Sor'Hen", "mining_3", 0, 121, 225)));
        NpcMemory.write(f, m.json());
        assertEquals(Set.copyOf(m.all()), Set.copyOf(NpcMemory.load(f).all()));
        assertEquals(m.json(), NpcMemory.load(f).json());
        assertEquals(List.of(), NpcMemory.load(dir.resolve("none.json")).all());
    }

    @Test
    void aBrokenFileIsSetAsideNotFatal(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("npcs.json");
        for (String broken : new String[] {"{\"islands\": {\"hub\": [", "", "[]", "nonsense", "{\"islands\": 3}"}) {
            Files.writeString(f, broken);
            assertEquals(List.of(), NpcMemory.load(f).all(), broken);
            assertTrue(Files.exists(dir.resolve("npcs.json.broken")), "kept for a look: " + broken);
            Files.delete(dir.resolve("npcs.json.broken"));
        }
        Files.writeString(f, "{\"islands\":{\"hub\":[{\"name\":\"Kat\",\"x\":1,\"y\":2,\"z\":3},{\"name\":\"Bad\",\"x\":\"q\"},7],\"x\":null}}");
        assertEquals(List.of(new NpcSpot("Kat", "hub", 1, 2, 3)), NpcMemory.load(f).all(), "what can be read is kept");
    }

    @Test
    void aLobbysNpcsAreNotSaved() {
        NpcMemory m = new NpcMemory();
        m.see(List.of(jerry(10), new NpcSpot("Odawa", "crystal_hollows", 300, 100, 300)));
        assertFalse(m.json().contains("Odawa"));
        m.leftLobby();
        assertEquals(List.of(jerry(10)), m.all());
    }

    private static NpcSpot smith(double x) {
        return new NpcSpot("Weaponsmith", "hub", x, 70, 0);
    }

    @Test
    void seeingOneOfTwoWithTheSameNameKeepsTheOther() {
        NpcMemory m = new NpcMemory();
        m.see(List.of(smith(0)));
        assertTrue(m.see(List.of(smith(90))));
        assertEquals(Set.of(smith(0), smith(90)), Set.copyOf(m.all()));
        assertFalse(m.see(List.of(smith(0))));
        assertEquals(2, m.all().size());
        assertTrue(m.see(List.of(smith(3))), "a few steps are the same one");
        assertEquals(Set.of(smith(3), smith(90)), Set.copyOf(m.all()));
    }

    @Test
    void anNpcThatWasMovedIsOneAgainOnceItsOldSpotIsSeenEmpty() {
        NpcMemory m = new NpcMemory();
        m.see(List.of(jerry(10)));
        m.see(List.of(jerry(50)));
        for (int i = 0; i < NpcMemory.MISSES; i++) {
            m.missing("private_island", 12, 100, 30, List.of(jerry(50))); // he is in sight, but over there
        }
        assertEquals(List.of(jerry(50)), m.all());
    }

    private static void lookAt(NpcMemory m, NpcSpot listed, int times, NpcSpot... present) {
        for (int i = 0; i < times; i++) {
            m.lookAtListed(List.of(listed), listed.island(), listed.x() + 2, listed.y(), listed.z(), List.of(present));
        }
    }

    @Test
    void aListedSpotSeenEmptyIsRememberedUntilSomebodyIsThereAgain(@TempDir Path dir) throws Exception {
        NpcMemory m = new NpcMemory();
        int version = m.version();
        lookAt(m, smith(0), NpcMemory.MISSES - 1);
        lookAt(m, smith(0), 1, smith(9)); // there, a little beside it
        lookAt(m, smith(0), NpcMemory.MISSES - 1);
        assertEquals(Set.of(), m.empty());
        m.lookAtListed(List.of(smith(0)), "hub", 40, 70, 0, List.of()); // too far off to tell: starts over
        lookAt(m, smith(0), NpcMemory.MISSES - 1);
        assertEquals(Set.of(), m.empty());
        assertEquals(version, m.version(), "no news so far");
        lookAt(m, smith(0), 1, smith(60));
        assertEquals(Set.of(smith(0)), m.empty());
        assertTrue(m.version() > version);

        Path f = dir.resolve("npcs.json");
        NpcMemory.write(f, m.json());
        NpcMemory loaded = NpcMemory.load(f);
        assertEquals(Set.of(smith(0)), loaded.empty());
        assertEquals(List.of(), loaded.all(), "nobody is there");

        assertTrue(loaded.lookAtListed(List.of(smith(0)), "hub", 5, 70, 0, List.of(smith(0))));
        assertEquals(Set.of(), loaded.empty());
    }

    @Test
    void aSpotOfALobbyIsEmptyForThatLobbyOnly() {
        NpcMemory m = new NpcMemory();
        lookAt(m, new NpcSpot("Odawa", "crystal_hollows", 300, 100, 300), NpcMemory.MISSES);
        assertEquals(1, m.empty().size());
        assertFalse(m.json().contains("Odawa"));
        m.leftLobby();
        assertEquals(Set.of(), m.empty());
    }

    @Test
    void gardenNpcsAreNotSavedBecauseVisitorsLeave() {
        NpcMemory m = new NpcMemory();
        m.see(List.of(new NpcSpot("Jacob", "garden", 1, 70, 1)));
        assertFalse(m.json().contains("Jacob"));
        m.leftLobby();
        assertEquals(List.of(), m.all());
    }
}
