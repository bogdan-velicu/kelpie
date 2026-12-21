package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.util.hypixel.NpcSearch.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What {@code /kelpie findnpc} does with a name. */
class NpcSearchTest {
    private static final NpcPlace HOME = NpcPlace.of("Private Island", false, "Your Island", "SKYBLOCK", "");
    private static final NpcPlace GARDEN = NpcPlace.of("Garden", false, "Plot - 3", "SKYBLOCK", "");
    private static final NpcPlace VISITING = NpcPlace.of("Private Island", false, "Your Island", "SKYBLOCK GUEST", "");
    private static final NpcPlace HUB = NpcPlace.of("Hub", false, "Village", "SKYBLOCK", "");

    private static NpcSearch search(String q, NpcPlace here, NpcSpot... remembered) {
        return NpcSearch.of(q, here, NpcDirectory.merge(List.of(), List.of(remembered), NpcDirectory.shipped()));
    }

    @Test
    void jerryNotSeenOnYourIslandYetStartsNoSearchForTheOneInTheRift() {
        for (NpcPlace here : List.of(HOME, GARDEN)) {
            NpcSearch s = search("jerry", here);
            assertEquals(Kind.CHOOSE, s.kind(), "nothing starts by itself");
            assertEquals(List.of("rift"), s.options().stream().map(e -> e.spot().island()).toList());
            assertTrue(s.message().contains("Jerry hasn't been seen on " + NpcPlace.label(here.island()) + " yet"), s.message());
            assertTrue(s.message().contains("come near"), s.message());
        }
    }

    @Test
    void onSomebodyElsesIslandNeither() {
        NpcSearch s = search("jerry", VISITING);
        assertEquals(Kind.CHOOSE, s.kind());
        assertTrue(s.message().contains("isn't in sight here"), s.message());
        assertFalse(s.message().contains("your"), s.message());
    }

    @Test
    void jerryRememberedOnYourIslandIsTheOne() {
        NpcSearch s = search("jerry", HOME, new NpcSpot("Jerry", "private_island", 3, 100, 3));
        assertEquals(Kind.GO, s.kind());
        assertEquals("private_island", s.options().getFirst().spot().island());
    }

    @Test
    void fromAnIslandWithAListTheOnlyOneElsewhereIsMeant() {
        assertEquals(Kind.ELSEWHERE, search("sorhen", HUB).kind());
        assertEquals(Kind.GO, search("kat", HUB).kind());
        assertEquals(Kind.CHOOSE, search("argofay trafficker", HUB).kind());
    }

    @Test
    void beforeTheIslandIsKnownNothingStarts() {
        NpcPlace notYet = NpcPlace.of("", false, "", "", "");
        NpcPlace whose = NpcPlace.of("Private Island", false, "", "", "");
        for (NpcPlace here : List.of(notYet, whose)) {
            for (String q : List.of("jerry", "kat")) {
                NpcSearch s = search(q, here);
                assertEquals(Kind.CHOOSE, s.kind(), q);
                assertTrue(s.message().contains("don't know yet which island"), s.message());
                assertFalse(s.options().isEmpty(), "but they are listed");
            }
        }
        NpcSpot inSight = new NpcSpot("Kat", "", 1, 70, 1);
        assertEquals(Kind.GO, NpcSearch.of("kat", notYet, NpcDirectory.merge(List.of(inSight), List.of(), NpcDirectory.shipped())).kind());
        assertEquals(Kind.ELSEWHERE, search("jerry", NpcPlace.of("Catacombs", true, "", "SKYBLOCK", "")).kind(), "a dungeon is known");
    }

    @Test
    void anUnknownNameSaysWhatIsLearnedHere() {
        NpcSearch s = search("jery", HOME);
        assertEquals(Kind.UNKNOWN, s.kind());
        assertTrue(s.message().contains("Did you mean Jerry") && s.message().contains("come near"), s.message());
        assertFalse(search("jery", HUB).message().contains("come near"));
    }
}
