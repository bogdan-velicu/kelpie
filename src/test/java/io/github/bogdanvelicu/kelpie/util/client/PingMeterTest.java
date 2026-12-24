package io.github.bogdanvelicu.kelpie.util.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PingMeterTest {
    @Test
    void asksOnceASecond() {
        PingMeter m = new PingMeter();
        assertTrue(m.due(5_000));
        assertFalse(m.due(5_950));
        assertTrue(m.due(6_000));
    }

    @Test
    void oneLateAnswerDoesNotCountButAChangeDoes() {
        PingMeter m = new PingMeter();
        long now = 100_000;
        for (int ms : new int[] {40, 42, 600, 41, 43}) {
            now += 1_000;
            m.add(now - ms, now);
        }
        assertEquals(42, m.middle(now));
        for (int i = 0; i < 3; i++) {
            now += 1_000;
            m.add(now - 120, now);
        }
        assertEquals(120, m.middle(now), "a connection that got slower, three seconds later");
    }

    @Test
    void anOldAnswerIsNone() {
        PingMeter m = new PingMeter();
        m.add(1_000, 1_050);
        assertEquals(50, m.middle(2_000));
        assertEquals(-1, m.middle(1_051 + PingMeter.OLD_MS));
        m.add(5_000, 4_000);
        assertEquals(-1, m.middle(1_051 + PingMeter.OLD_MS), "an answer to nothing");
    }

    @Test
    void withoutAnAnswerTheListsAreAskedAndPlaceholdersSkipped() {
        assertEquals(80, PingMeter.choose(80, 45, 60));
        assertEquals(0, PingMeter.choose(0, 45, 60));
        assertEquals(45, PingMeter.choose(-1, 45, 60));
        assertEquals(60, PingMeter.choose(-1, 1, 60));
        assertEquals(PingMeter.GUESS_MS, PingMeter.choose(-1, 0, -1));
        assertEquals(1_000, PingMeter.choose(-1, 60_000, 0));
    }
}
