package io.github.bogdanvelicu.kelpie.util.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IncidentsTest {
    @BeforeEach
    void reset() {
        Incidents.reset();
    }

    @Test
    void theSamePlaceWithin10MinutesIsCounted() {
        String sig = Incidents.signature("walk_failed", "Dwarven Mines", 10, 100, 10);
        assertTrue(Incidents.allow(sig, 0));
        assertFalse(Incidents.allow(sig, 5 * 60_000L));
        assertTrue(Incidents.allow(sig, 10 * 60_000L + 1));
    }

    @Test
    void twentyADay() {
        int saved = 0;
        for (int i = 0; i < 25; i++) {
            if (Incidents.allow("check|area|" + i, i)) {
                saved++;
            }
        }
        assertEquals(20, saved);
        assertTrue(Incidents.allow("check|area|next-day", Incidents.DAY_MS + 1));
    }

    @Test
    void positionsRoundTo8Blocks() {
        assertEquals(Incidents.signature("c", "a", 7, 7, 7), Incidents.signature("c", "a", 0, 0, 0));
        assertNotEquals(Incidents.signature("c", "a", 8, 0, 0), Incidents.signature("c", "a", 0, 0, 0));
    }

    @Test
    void aRepeatIsCountedOnTheAttempt() {
        List<String> notes = new ArrayList<>();
        Incidents.writer(n -> {
            notes.add(n);
            return "bug-x.txt";
        });
        Attempt a = new Attempt("Test", "walk", "", 0, null, null);
        int[] at = {1, 2, 3};
        assertTrue(Incidents.report("walk_failed", "no path", a, "Mines", at));
        assertFalse(Incidents.report("walk_failed", "no path", a, "Mines", at));
        assertEquals(List.of("auto: walk_failed - no path"), notes);
        assertEquals("bug-x.txt", a.incident);
        assertEquals(1, a.repeat);
        Incidents.writer(n -> null);
    }
}
