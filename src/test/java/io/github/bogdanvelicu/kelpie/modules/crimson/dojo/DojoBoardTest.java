package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DojoBoardTest {
    @Test
    void readsTheTestAndItsPoints() {
        DojoBoard b = DojoBoard.parse(List.of("12/22/26", "\u23e3 \u00a7aDojo Ar\ud83d\udd2eena", "Challenge: \u00a7bCont\u26bdrol",
                "Points: \u00a7e1,2\ud83c\udf6d34 \u00a77(+20)"));
        assertTrue(b.arena());
        assertEquals(Challenge.CONTROL, b.challenge());
        assertEquals(1234, b.points());
    }

    @Test
    void everyTestIsKnown() {
        for (Challenge c : Challenge.values()) {
            assertEquals(c, DojoBoard.parse(List.of("Challenge: " + c.label())).challenge());
        }
        assertNull(DojoBoard.parse(List.of("Challenge: Cooking", "Points: many")).challenge());
        assertEquals(new DojoBoard(false, null, 0), DojoBoard.parse(List.of()));
    }

    @Test
    void ranksAreTwoHundredPointsApart() {
        assertEquals("none", DojoBoard.rank(199));
        assertEquals("D", DojoBoard.rank(200));
        assertEquals("A", DojoBoard.rank(999));
        assertEquals("S", DojoBoard.rank(1000));
        assertEquals("S", DojoBoard.rank(5000));
    }

    @Test
    void onlyTheServersLineEndsATest() {
        assertTrue(DojoBoard.ends("\u00a7a\u00a7l   CHALLENGE COMPLETED"));
        assertTrue(DojoBoard.ends("CHALLENGE FAILED"));
        assertFalse(DojoBoard.ends("Party > somebody: CHALLENGE COMPLETED"));
        assertFalse(DojoBoard.ends("challenge accepted"));
    }

    @Test
    void latencyPrefersWhatIsSetAndSkipsPlaceholders() {
        assertEquals(80, Latency.roundTripMs(80, 45, 60));
        assertEquals(45, Latency.roundTripMs(0, 45, 60));
        assertEquals(60, Latency.roundTripMs(0, 1, 60));
        assertEquals(Latency.GUESS_MS, Latency.roundTripMs(0, 0, -1));
        assertEquals(1000, Latency.roundTripMs(0, 60_000, 0));
    }
}
