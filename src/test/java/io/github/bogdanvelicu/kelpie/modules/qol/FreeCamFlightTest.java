package io.github.bogdanvelicu.kelpie.modules.qol;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** How the Free Cam flies and turns. */
class FreeCamFlightTest {
    private static final Vec3 START = new Vec3(10, 70, -5);

    private static FreeCamFlight facing(float yaw, float pitch) {
        return new FreeCamFlight(START, yaw, pitch);
    }

    /** Where a second of flying gets it, from where it started. */
    private static Vec3 second(FreeCamFlight f, int forward, int left, int up) {
        for (int tick = 0; tick < 20; tick++) {
            f.tick(forward, left, up, 20, 8);
        }
        return f.position(1).subtract(START);
    }

    private static void assertClose(Vec3 expected, Vec3 actual) {
        assertEquals(0, expected.distanceTo(actual), 1e-3, "expected " + expected + " but was " + actual);
    }

    @Test
    void itStartsWhereItIsPut() {
        FreeCamFlight f = facing(30, -20);
        assertEquals(START, f.position(0));
        assertEquals(START, f.position(1));
        assertEquals(30, f.yaw());
        assertEquals(-20, f.pitch());
    }

    @Test
    void theKeysGoWhereItLooksAsTheyDoForThePlayer() {
        // Yaw 0 is south (+z), 90 west (-x).
        assertClose(new Vec3(0, 0, 20), second(facing(0, 0), 1, 0, 0));
        assertClose(new Vec3(20, 0, 0), second(facing(0, 0), 0, 1, 0));
        assertClose(new Vec3(-20, 0, 0), second(facing(90, 0), 1, 0, 0));
        assertClose(new Vec3(0, 0, -20), second(facing(90, 0), 0, -1, 0));
        assertClose(new Vec3(0, 0, -20), second(facing(0, 0), -1, 0, 0));
    }

    @Test
    void lookingUpOrDownDoesNotChangeTheWayAlongTheGround() {
        assertClose(new Vec3(0, 0, 20), second(facing(0, 90), 1, 0, 0));
        assertClose(new Vec3(0, 0, 20), second(facing(0, -45), 1, 0, 0));
    }

    @Test
    void diagonalIsNotFaster() {
        assertEquals(20, second(facing(37, 0), 1, 1, 0).length(), 1e-3);
        assertEquals(20, second(facing(37, 0), -1, 1, 0).length(), 1e-3);
    }

    @Test
    void upAndDownHaveTheirOwnSpeed() {
        assertClose(new Vec3(0, 8, 0), second(facing(0, 0), 0, 0, 1));
        assertClose(new Vec3(0, -8, 20), second(facing(0, 0), 1, 0, -1));
    }

    @Test
    void framesBetweenTicksAreEvenlySpaced() {
        FreeCamFlight f = facing(0, 0);
        f.tick(1, 0, 0, 20, 20);
        for (int tick = 0; tick < 3; tick++) {
            assertClose(START.add(0, 0, tick), f.position(0));
            assertClose(START.add(0, 0, tick + 0.25), f.position(0.25f));
            assertClose(START.add(0, 0, tick + 1), f.position(1));
            f.tick(1, 0, 0, 20, 20);
        }
        f.tick(0, 0, 0, 20, 20);
        assertEquals(f.position(0), f.position(1), "it stops at once");
    }

    @Test
    void theMouseTurnsItAsVanillaTurnsThePlayer() {
        FreeCamFlight f = facing(30, 10);
        f.turn(100, -40);
        assertEquals(45, f.yaw(), 1e-4);
        assertEquals(4, f.pitch(), 1e-4);
    }

    @Test
    void pitchStopsAtStraightUpAndDown() {
        FreeCamFlight f = facing(0, 0);
        f.turn(0, 5000);
        assertEquals(90, f.pitch());
        f.turn(0, -10);
        assertEquals(88.5, f.pitch(), 1e-4);
        f.turn(0, -5000);
        assertEquals(-90, f.pitch());
    }
}
