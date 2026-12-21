package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TravelModeTest {
    private static void expect(String mode, boolean teleport, boolean air, boolean direct) {
        PathSettings s = TravelMode.settings(mode, 120);
        assertEquals(teleport, s.teleport, mode + ": teleport");
        assertEquals(air, s.airTravel, mode + ": air travel");
        assertEquals(direct, s.direct, mode + ": direct");
        assertEquals(120, s.manaReserve, mode + ": mana kept back");
    }

    @Test
    void everyModeHasItsMovementRules() {
        expect(TravelMode.WALK, false, false, false);
        expect(TravelMode.DIRECT, true, false, true);
        expect(TravelMode.GROUND, true, false, false);
        expect(TravelMode.AERIAL, true, true, false);
    }
}
