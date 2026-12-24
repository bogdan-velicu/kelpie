package io.github.bogdanvelicu.kelpie.util.path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TravelPaceTest {
    @BeforeEach
    @AfterEach
    void reset() {
        TravelPace.reset();
    }

    @Test
    void aFewLagSpikesChangeNothing() {
        for (int i = 0; i < 6; i++) {
            TravelPace.hop(60, 0);
            TravelPace.run(900, 100);
        }
        assertEquals(TravelPace.HOP_TICKS, TravelPace.hopTicks(), 1e-9);
        assertEquals(1, TravelPace.runAllowance(), 1e-9);
    }

    @Test
    void learnsAPlayersPaceWithoutTheTurns() {
        for (int i = 0; i < TravelPace.KEEP; i++) {
            TravelPace.hop(12, 3);
            TravelPace.run(130, 100);
        }
        assertEquals(9, TravelPace.hopTicks(), 1e-9);
        assertEquals(1.3, TravelPace.runAllowance(), 1e-9);
    }

    @Test
    void staysWithinBounds() {
        for (int i = 0; i < TravelPace.KEEP; i++) {
            TravelPace.hop(500, 0);
            TravelPace.run(1, 100);
            TravelPace.run(10, 5); // too short to say anything
        }
        assertEquals(TravelPace.MAX_HOP, TravelPace.hopTicks(), 1e-9);
        assertEquals(TravelPace.MIN_ALLOWANCE, TravelPace.runAllowance(), 1e-9);
    }

    @Test
    void aSpeedBonusCountsOnlyOnceSeen() {
        SpeedBonus b = new SpeedBonus();
        assertEquals(0, b.saves(200));
        b.click(0, 0.4);
        for (int t = 1; t <= 30; t++) {
            b.tick(t, 0.4);
        }
        assertEquals(0, b.saves(200), "the click did nothing");
        b.click(40, 0.4);
        for (int t = 41; t <= 160; t++) {
            b.tick(t, t >= 45 && t < 105 ? 0.5 : 0.4);
            assertEquals(t >= 45 && t < 105, b.active());
        }
        assertFalse(b.active());
        assertEquals(60 * (1 - 1 / 1.25), b.saves(200), 1e-6);
        assertTrue(b.saves(10) < b.saves(200), "a short run gains less");
    }
}
