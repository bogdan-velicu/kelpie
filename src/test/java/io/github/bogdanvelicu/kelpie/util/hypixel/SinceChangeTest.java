package io.github.bogdanvelicu.kelpie.util.hypixel;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An "Area:" line only counts for the world it arrived in, however long ago the change was. */
class SinceChangeTest {
    @Test
    void aLineOfTheLastWorldIsOld() {
        Object hub = new Object();
        Object mines = new Object();
        SinceChange s = new SinceChange();
        assertFalse(s.area(hub));
        s.tab(List.of("Players (12)", "§b§lArea: §7Hub", " Profile: Banana"), hub);
        assertTrue(s.area(hub) && s.profile(hub));
        assertFalse(s.area(mines), "still the Hub's line");
        s.tab(List.of("[441] Some_Player", "Server: m12"), mines);
        assertFalse(s.area(mines), "other lines say nothing about the place");
        s.tab(List.of("Dungeon: Catacombs"), mines);
        assertTrue(s.area(mines));
        assertFalse(s.profile(mines));
        assertFalse(s.area(null), "no world");
    }

    @Test
    void theSidebarsTitleToo() {
        Object home = new Object();
        SinceChange s = new SinceChange();
        s.title(home);
        assertTrue(s.titled(home));
        assertFalse(s.titled(new Object()));
    }
}
