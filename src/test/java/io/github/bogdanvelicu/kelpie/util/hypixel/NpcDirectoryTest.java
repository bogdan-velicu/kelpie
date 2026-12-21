package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.util.hypixel.NpcDirectory.Entry;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcDirectory.Source;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which NPC a name means, and which of the known positions counts. */
class NpcDirectoryTest {
    private static NpcSpot at(String name, String island, double x) {
        return new NpcSpot(name, island, x, 70, 0);
    }

    private static final List<NpcSpot> SHIPPED = List.of(at("Jerry", "rift", 1), at("St. Jerry", "winter", 2),
            at("Baker", "hub", 3), at("Bartender", "hub", 4), at("Queen Mismyla", "mining_3", 5));

    private static NpcDirectory.Result find(String q, String here, List<NpcSpot> loaded, List<NpcSpot> remembered) {
        return NpcDirectory.find(q, here, NpcDirectory.merge(loaded, remembered, SHIPPED));
    }

    @Test
    void theShippedListLoads() {
        List<NpcSpot> all = NpcDirectory.shipped();
        assertTrue(all.size() > 450, all.size() + " NPCs");
        for (NpcSpot s : all) {
            assertTrue(!s.name().contains("NPC)") && !s.name().contains("§") && s.name().equals(s.name().trim()), s.toString());
        }
        assertTrue(all.contains(new NpcSpot("Jerry", "rift", -85.5, 21, 4.5)));
    }

    @Test
    void brokenLinesAreLeftOut() {
        assertEquals(1, NpcDirectory.parse(List.of("# note", "", "hub|1|2|3|Kat", "hub|1|2|Kat", "hub|a|2|3|Kat", "hub|1|2|3|")).size());
    }

    @Test
    void loadedBeatsRememberedBeatsShippedAndNobodyIsListedTwice() {
        var r = find("baker", "hub", List.of(at("Baker", "hub", 13)), List.of(at("Baker", "hub", 9)));
        assertEquals(List.of(new Entry(at("Baker", "hub", 13), Source.LOADED)), r.here());
        r = find("baker", "hub", List.of(), List.of(at("Baker", "hub", 9)));
        assertEquals(List.of(new Entry(at("Baker", "hub", 9), Source.REMEMBERED)), r.here());
        r = find("baker", "hub", List.of(), List.of());
        assertEquals(List.of(new Entry(at("Baker", "hub", 3), Source.SHIPPED)), r.here());
    }

    @Test
    void sameNameElsewhereIsSomebodyElse() {
        var r = find("jerry", "private_island", List.of(), List.of(at("Jerry", "private_island", 10)));
        assertEquals("private_island", r.here().getFirst().spot().island());
        assertEquals(1, r.here().size());
        assertEquals(List.of("rift"), r.elsewhere().stream().map(e -> e.spot().island()).toList(), "and no St. Jerry");
    }

    @Test
    void exactBeatsPartialAndPunctuationDoesNotMatter() {
        assertEquals(1, find("bar", "hub", List.of(), List.of()).here().size());
        assertEquals(2, find("ba", "hub", List.of(), List.of()).here().size());
        assertEquals("St. Jerry", find("st jerry", "hub", List.of(), List.of()).elsewhere().getFirst().spot().name());
        assertEquals("Queen Mismyla", find(" MISMYLA ", "hub", List.of(), List.of()).elsewhere().getFirst().spot().name());
        assertTrue(find("", "hub", List.of(), List.of()).isEmpty());
    }

    @Test
    void twoOfOneNameOnOneIslandStayTwo() {
        var all = NpcDirectory.merge(List.of(at("Guard", "hub", 11)), List.of(),
                List.of(at("Guard", "hub", 10), at("Guard", "hub", 200)));
        assertEquals(List.of(11.0, 200.0), all.stream().map(e -> e.spot().x()).toList());
    }

    @Test
    void closeNames() {
        var all = NpcDirectory.merge(List.of(), List.of(), SHIPPED);
        assertEquals("Jerry", NpcDirectory.closeNames("jery", all).getFirst());
        assertTrue(NpcDirectory.closeNames("mismila", all).contains("Queen Mismyla"));
        assertEquals(List.of(), NpcDirectory.closeNames("xqzwv", all));
        assertTrue(NpcDirectory.closeNames("ba", NpcDirectory.merge(List.of(), List.of(), NpcDirectory.shipped())).size() <= 3);
    }

    @Test
    void completionOffersThisIslandFirst() {
        var all = NpcDirectory.merge(List.of(), List.of(), SHIPPED);
        assertEquals(List.of("Baker", "Bartender"), NpcDirectory.completions("", "hub", all));
        assertEquals(List.of("Jerry", "St. Jerry"), NpcDirectory.completions("je", "hub", all));
    }

    @Test
    void anotherOneOfTheNameFarAwayDoesNotTakeTheListedOnesPlace() {
        var all = NpcDirectory.merge(List.of(at("Weaponsmith", "hub", 200)), List.of(at("Baker", "hub", 300)),
                List.of(at("Weaponsmith", "hub", 10), at("Baker", "hub", 3)));
        assertEquals(List.of(200.0, 300.0, 10.0, 3.0), all.stream().map(e -> e.spot().x()).toList());
    }

    @Test
    void aListedSpotSeenEmptyIsNoSecondMatch() {
        NpcSpot old = at("Weaponsmith", "hub", 10);
        NpcSpot moved = at("Weaponsmith", "hub", 200);
        assertEquals(List.of(moved), spots(NpcDirectory.merge(List.of(), List.of(moved), List.of(old), Set.of(old))));
        assertEquals(List.of(moved), spots(NpcDirectory.merge(List.of(moved), List.of(), List.of(old), Set.of(old))));
        assertEquals(List.of(moved), spots(NpcDirectory.merge(List.of(), List.of(), List.of(old, moved), Set.of(old))));
        assertEquals(List.of(old), spots(NpcDirectory.merge(List.of(), List.of(), List.of(old), Set.of(old))),
                "the only place known of stays: some come and go");
        NpcSpot rift = at("Weaponsmith", "rift", 10);
        assertEquals(List.of(rift, old), spots(NpcDirectory.merge(List.of(), List.of(rift), List.of(old), Set.of(old))),
                "another island's is somebody else");
    }

    private static List<NpcSpot> spots(List<Entry> all) {
        return all.stream().map(Entry::spot).toList();
    }

    @Test
    void numbersInTheListAreNotInTheNames() {
        for (NpcSpot s : NpcDirectory.shipped()) {
            assertTrue(s.name().chars().noneMatch(Character::isDigit), "a tag floats without it: " + s);
        }
        assertEquals(4, NpcDirectory.shipped().stream().filter(s -> s.name().equals("Argofay Trafficker")).count());
    }

    /** Typing a name must not put the list together again for every letter: counts the work, not the time. */
    @Test
    void typingDoesNoWorkTwice() {
        List<NpcSpot> remembered = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            remembered.add(at("Somebody " + (char) ('a' + i % 26), "hub", i * 40));
        }
        List<NpcSpot> loaded = List.of(at("Kat", "hub", 10), at("Jerry", "hub", 20));
        NpcDirectory.Cache cache = new NpcDirectory.Cache(NpcDirectory.shipped());
        cache.get(loaded, 1, () -> remembered, Set::of);
        assertEquals(1, cache.builds);
        long before = NpcDirectory.normalised;
        for (String typed : new String[] {"q", "qu", "que", "quee", "queen", "queen ", "queen m"}) {
            NpcDirectory.completions(typed, "hub", cache.get(List.copyOf(loaded), 1, () -> remembered, Set::of));
        }
        assertEquals(1, cache.builds, "nothing changed");
        assertEquals(7, NpcDirectory.normalised - before, "only what was typed is worked on");
        before = NpcDirectory.normalised;
        cache.get(List.of(at("Kat", "hub", 12)), 1, () -> remembered, Set::of);
        cache.get(List.of(at("Kat", "hub", 12)), 2, () -> remembered, Set::of);
        assertEquals(3, cache.builds, "somebody moved, then the memory changed");
        assertTrue(NpcDirectory.normalised - before <= 2 + remembered.size(), "the shipped names are prepared once");
    }
}
