package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.rotation.CameraSim;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The walking camera is quick, as it was when it was played and liked: 60 or 150 degrees in about 5 ticks, without jolts. */
class HumanLookTest {
    private record Turned(int ticks, float peak, float jolt) {
    }

    private static Turned turn(float angle, long seed) {
        HumanLook look = new HumanLook(seed);
        CameraSim cam = new CameraSim(0, 5);
        float peak = 0, jolt = 0;
        int done = -1;
        for (int t = 0; t < 80; t++) {
            float want = t < 20 ? 0 : angle;
            float[] a = look.update(want, 5, false);
            jolt = Math.max(jolt, cam.turn(a[0], a[1], look.turnSpeed(cam.off(a[0], a[1]))));
            peak = Math.max(peak, cam.speed());
            if (done < 0 && t >= 20 && Math.abs(cam.yaw() - angle) < angle * 0.1) {
                done = t - 20;
            }
        }
        return new Turned(done, peak, jolt);
    }

    @Test
    void turnsQuicklyWithoutJolts() {
        for (long seed = 1; seed < 30; seed++) {
            Turned t60 = turn(60, seed);
            assertTrue(t60.ticks >= 3 && t60.ticks <= 6, "60 degrees: " + t60);
            assertTrue(t60.peak >= 15 && t60.peak <= 25, "60 degrees: " + t60);
            assertTrue(t60.jolt <= 11, "60 degrees: " + t60);
            Turned t150 = turn(150, seed);
            assertTrue(t150.ticks >= 4 && t150.ticks <= 7, "150 degrees: " + t150);
            assertTrue(t150.peak >= 35 && t150.peak <= 46, "150 degrees: " + t150);
            assertTrue(t150.jolt <= 23, "150 degrees: " + t150);
        }
    }

    @Test
    void setsOffWithoutAFlick() {
        HumanLook look = new HumanLook(3);
        CameraSim cam = new CameraSim(0, 5);
        for (int t = 0; t < 30; t++) {
            float[] a = look.update(170, 5, false);
            cam.turn(a[0], a[1], look.turnSpeed(cam.off(a[0], a[1])));
            assertTrue(cam.speed() <= 30, "turned " + cam.speed() + " in tick " + t);
        }
        assertTrue(cam.off(170, 5) < 6, "never got there");
    }

    @Test
    void restsOnAStraightWay() {
        HumanLook look = new HumanLook(7);
        CameraSim cam = new CameraSim(0, 5);
        for (int t = 0; t < 400; t++) {
            float[] a = look.update((float) (1.5 * Math.sin(t * 0.9)), 5, false); // the heading jitters a little
            cam.turn(a[0], a[1], look.turnSpeed(cam.off(a[0], a[1])));
            assertTrue(t < 10 || cam.speed() < 1.2, "twitches by " + cam.speed() + " at tick " + t);
        }
    }
}
