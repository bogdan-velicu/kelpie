package io.github.bogdanvelicu.kelpie.util.path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The teleport model on made-up worlds (pure geometry, no Minecraft classes needed). */
class TransmissionTest {
    static final Transmission.Free OPEN = (x, y, z) -> true;

    @Test
    void aClickInOpenAirGoesTheFullRange() {
        // yaw 0 faces +z
        int[] l = Transmission.hop(OPEN, 0.5, 100, 0.5, Transmission.dir(0, 0), 8);
        assertArrayEquals(new int[] {0, 100, 8, 0}, l);
    }

    @Test
    void aWallCutsTheClickShort() {
        Transmission.Free wall = (x, y, z) -> z != 5;
        int[] l = Transmission.hop(wall, 0.5, 100, 0.5, Transmission.dir(0, 0), 8);
        assertEquals(4, l[2]);
        assertEquals(1, l[3], "marked as blocked");
    }

    @Test
    void roomyNeedsClearanceBesideTheLine() {
        double[] north = Transmission.dir(0, 0);
        assertTrue(Transmission.roomy(OPEN, 0.5, 100, 0.5, north, 8, Transmission.MARGIN));
        // a wall at x = 1 runs alongside; from x 0.8 the line passes 0.2 from it
        Transmission.Free sideWall = (x, y, z) -> x != 1;
        assertTrue(Transmission.roomy(sideWall, 0.5, 100, 0.5, north, 8, Transmission.MARGIN));
        assertFalse(Transmission.roomy(sideWall, 0.8, 100, 0.5, north, 8, Transmission.MARGIN));
    }
}
