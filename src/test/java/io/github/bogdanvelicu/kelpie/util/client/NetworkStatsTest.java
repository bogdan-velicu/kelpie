package io.github.bogdanvelicu.kelpie.util.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NetworkStatsTest {
    @BeforeEach
    @AfterEach
    void reset() {
        NetworkStats.reset();
    }

    /** World-time updates 20 server ticks apart, {@code ticks} client ticks between two. */
    private static void updates(int... ticks) {
        NetworkStats.onTimeUpdate(0);
        for (int i = 0; i < ticks.length; i++) {
            for (int t = 0; t < ticks[i]; t++) {
                NetworkStats.onClientTick();
            }
            NetworkStats.onTimeUpdate(20L * (i + 1));
        }
    }

    @Test
    void aTickSoonerOrLaterIsStillFullSpeed() {
        updates(20, 21, 19, 21, 20, 21, 19);
        assertEquals(1, NetworkStats.serverPace(), 0);
    }

    @Test
    void aSlowServerIsMeasuredInClientTicks() {
        updates(30, 30, 30, 30, 30, 30, 30, 30, 30, 30);
        assertEquals(2 / 3.0, NetworkStats.serverPace(), 0.02);
    }
}
