package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TravelTest {
    @Test
    void theSwitchDecidesOverTeleports() {
        for (boolean on : new boolean[] {true, false}) {
            PathSettings s = Travel.settings(on, 120);
            assertEquals(on, s.teleport);
            assertEquals(120, s.manaReserve);
        }
    }

    @Test
    void teleportingIsOnUnlessTurnedOff() {
        assertTrue(Travel.settings().teleport);
    }
}
