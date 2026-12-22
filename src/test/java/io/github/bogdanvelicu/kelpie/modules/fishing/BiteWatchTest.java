package io.github.bogdanvelicu.kelpie.modules.fishing;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BiteWatchTest {
    private static BiteWatch.Tag tag(int id, double x, String text) {
        return new BiteWatch.Tag(id, x, 1, 0, text);
    }

    /** One tick at the origin, height {@code y}. */
    private static boolean tick(BiteWatch w, double y, BiteWatch.Liquid in, BiteWatch.Tag... tags) {
        return w.update(0, y, 0, in, List.of(tags), List.of());
    }

    @Test
    void readsTheTag() {
        assertEquals(BiteWatch.Reading.COUNTDOWN, BiteWatch.read("1.4"));
        assertEquals(BiteWatch.Reading.COUNTDOWN, BiteWatch.read(" 12.0s "));
        assertEquals(BiteWatch.Reading.BITE, BiteWatch.read("!!!"));
        assertEquals(BiteWatch.Reading.OTHER, BiteWatch.read("[Lv100] Squid 100/100"));
        assertEquals(BiteWatch.Reading.OTHER, BiteWatch.read("Wow!!!"));
        assertEquals(BiteWatch.Reading.OTHER, BiteWatch.read(""));
    }

    @Test
    void bitesWhenTheCountdownTurns() {
        BiteWatch w = new BiteWatch(List.of());
        assertFalse(tick(w, 0, BiteWatch.Liquid.LAVA, tag(1, 0.2, "1.4")));
        assertTrue(w.settled(), "a countdown means the bobber is fishing");
        assertTrue(tick(w, 0, BiteWatch.Liquid.LAVA, tag(1, 0.2, "!!!")));
        assertFalse(tick(w, 0, BiteWatch.Liquid.LAVA), "the bite is over");
    }

    @Test
    void lastCastsBiteIsNotThisOnes() {
        BiteWatch w = new BiteWatch(List.of(tag(1, 0, "!!!")));
        assertFalse(tick(w, 0, BiteWatch.Liquid.WATER, tag(1, 0, "!!!")));
        assertFalse(tick(w, 0, BiteWatch.Liquid.WATER, tag(1, 0, "2.0")));
        assertTrue(tick(w, 0, BiteWatch.Liquid.WATER, tag(1, 0, "!!!")), "the same stand, used again");
    }

    @Test
    void otherPlayersBites() {
        BiteWatch w = new BiteWatch(List.of());
        assertFalse(tick(w, 0, BiteWatch.Liquid.WATER, tag(1, 2, "!!!")), "too far off");
        assertFalse(w.update(0, 0, 0, BiteWatch.Liquid.WATER, List.of(tag(1, 1, "!!!")), List.of(new double[]{1.1, 0, 0})),
                "over somebody else's bobber");
        assertTrue(w.update(0, 0, 0, BiteWatch.Liquid.WATER, List.of(tag(1, 0.4, "!!!")), List.of(new double[]{1.1, 0, 0})));
    }

    @Test
    void waterDip() {
        BiteWatch w = new BiteWatch(List.of());
        double[] landing = {0.9, 0.5, 0.3, 0.4, 0.7, 0.9};
        for (double y : landing) {
            assertFalse(tick(w, y, BiteWatch.Liquid.WATER), "landing is no bite");
        }
        assertFalse(w.settled());
        for (int i = 0; i < 20; i++) {
            assertFalse(tick(w, 0.85 + 0.03 * (i % 3), BiteWatch.Liquid.WATER), "waves are no bite");
        }
        assertTrue(w.settled());
        assertTrue(tick(w, 0.6, BiteWatch.Liquid.WATER));
    }

    @Test
    void dipDoesNotCountOnceACountdownWasSeen() {
        BiteWatch w = new BiteWatch(List.of());
        tick(w, 0.9, BiteWatch.Liquid.WATER, tag(1, 0, "3.0"));
        for (int i = 0; i < 20; i++) {
            tick(w, 0.9, BiteWatch.Liquid.WATER);
        }
        assertFalse(tick(w, 0.5, BiteWatch.Liquid.WATER));
    }

    @Test
    void lavaSettlesButNeverDips() {
        BiteWatch w = new BiteWatch(List.of());
        for (int i = 0; i < BiteWatch.LAVA_TICKS - 1; i++) {
            assertFalse(tick(w, 0.9 - 0.1 * (i % 5), BiteWatch.Liquid.LAVA));
        }
        assertFalse(w.settled());
        tick(w, 0.9, BiteWatch.Liquid.LAVA);
        assertTrue(w.settled());
        assertFalse(tick(w, 0.2, BiteWatch.Liquid.LAVA));
    }

    @Test
    void neverSettlesOnLand() {
        BiteWatch w = new BiteWatch(List.of());
        for (int i = 0; i < 100; i++) {
            assertFalse(tick(w, 1, BiteWatch.Liquid.NONE));
        }
        assertFalse(w.settled());
    }
}
