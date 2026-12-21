package io.github.bogdanvelicu.kelpie.util.path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** When the walker already turns the camera to an upcoming teleport's aim (PathExecutor.turnEarly). */
class FlightTurnTest {
    @Test
    void anAimAlongTheWayIsTurnedToEarly() {
        assertTrue(PathExecutor.turnEarly(30f, 0f, 4.0));
        assertTrue(PathExecutor.turnEarly(-170f, 170f, 4.0), "across the -180/180 seam");
    }

    @Test
    void anAimBehindWaitsForTheLaunchSpot() {
        // Walking at yaw ~40 with the camera at ~-78 (119 degrees off): S held to the spot.
        assertFalse(PathExecutor.turnEarly(-78f, 40f, 3.0));
        assertFalse(PathExecutor.turnEarly(180f, 0f, 2.0));
        assertTrue(PathExecutor.turnEarly(180f, 0f, 1.0), "on the spot it turns whatever the aim");
    }
}
