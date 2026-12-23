package io.github.bogdanvelicu.kelpie.util.path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A flight in the Dwarven Mines that fell below its plan: the click back up ended 3.4 blocks past the planned block, the hop
 * did not count, and the next click went back for it, four times over.
 */
class FlightBounceTest {
    private static final Transmission.Free OPEN = (x, y, z) -> y >= (x >= 92 ? 148 : 100);
    private static final double RANGE = 8;

    private static PathNode flight() {
        List<PathNode.Hop> via = new ArrayList<>();
        for (int[] h : new int[][] {{39, 149, 15}, {46, 150, 18}, {53, 151, 21}, {60, 149, 24}, {67, 148, 27},
                {74, 147, 30}, {81, 146, 33}, {88, 148, 36}, {95, 148, 38}}) {
            via.add(new PathNode.Hop(h[0], h[1], h[2], -67f, h[0] < 60 ? -10f : 3f));
        }
        return new PathNode(95, 148, 38, PathNode.Move.FLIGHT, -67f, -10f, via.size(), via);
    }

    @Test
    void aClickThatEndedAsMeantHasMadeItsHop() {
        PathNode f = flight();
        FlightPilot.Click c = FlightPilot.clicked(OPEN, f, 2, 49.5, 149.31, 20.5, -70.1f, -30.2f, RANGE);
        assertNotNull(c);
        assertEquals(2, c.hop());
        // Where Hypixel put the player.
        assertEquals(2, FlightPilot.made(f, 2, 56.5, 153, 22.5), "by distance alone the hop is not made");
        assertEquals(3, FlightPilot.made(f, 2, c, 56.5, 153, 22.5));
        assertEquals(2, FlightPilot.made(f, 2, c, 49.5, 149.31, 20.5), "refused: nothing made");
    }

    /** Falling through a shaft in the Mines: heights by tick after the click, then where the click ended. */
    @Test
    void fallingIsNotTheClickThatWasMade() {
        double[] y = {160.54, 160.23, 159.85, 159.41};
        for (int i = 0; i < y.length; i++) {
            assertEquals(false, FlightPilot.teleported(156.5, 160.77, 32.5, -0.2254, i + 1, 156.5, y[i], 32.5), "fell to " + y[i]);
        }
        assertTrue(FlightPilot.teleported(156.5, 160.77, 32.5, -0.2254, 5, 160.5, 154, 34.5));
        assertTrue(FlightPilot.teleported(148.5, 176.31, 27.5, -0.6, 3, 150.5, 177, 27.5), "a short one up and aside");
        assertTrue(FlightPilot.teleported(10.5, 100, 10.5, -0.3, 3, 10.5, 92, 10.5), "straight down");
        assertEquals(false, FlightPilot.teleported(10.5, 100, 10.5, -0.3, 9, 10.5, 99, 10.5), "came to a floor");
    }

    @Test
    void itKeepsGoingForwardFromBelowThePlan() {
        PathNode f = flight();
        double x = 49.5, y = 149.31, z = 20.5;
        int made = 2;
        float yaw = -72f, pitch = -32f;
        for (int i = 0; i < 4; i++) {
            FlightPilot.Click c = FlightPilot.next(OPEN, f, made, x, y, z, yaw, pitch, RANGE, (a, b) -> true);
            assertNotNull(c, "click " + i);
            int[] l = c.landing();
            assertTrue(l[0] + 0.5 > x, "click " + i + " goes back from " + x + " to " + l[0]);
            made = FlightPilot.made(f, made, c, l[0] + 0.5, l[1], l[2] + 0.5);
            x = l[0] + 0.5;
            y = l[1] - 2; // the fall while the camera turned
            z = l[2] + 0.5;
            yaw = c.yaw();
            pitch = c.pitch();
        }
        assertTrue(x > 65, "got to " + x);
    }
}
