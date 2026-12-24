package io.github.bogdanvelicu.kelpie.modules.common;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TargetMotionTest {
    private static Vec3 at(double z) {
        return new Vec3(3, 64, z);
    }

    @Test
    void aGlidingMob() {
        TargetMotion m = new TargetMotion();
        for (int t = 0; t < 20; t++) {
            m.see(at(0.2 * t));
        }
        assertEquals(0.2, m.velocity().z, 1e-9);
        assertEquals(TargetMotion.GLIDE_LATE, m.late(), 0);
    }

    @Test
    void aMobThatJumpsFromPositionToPositionHasTheSameSpeed() {
        TargetMotion m = new TargetMotion();
        for (int t = 0; t < 30; t++) {
            m.see(at(0.45 * (t / 3)));
            if (t > 6) {
                assertEquals(0.15, m.velocity().z, 1e-9, "tick " + t);
                assertEquals(t % 3, m.late(), 0, "tick " + t);
            }
        }
    }

    @Test
    void aTurnCountsAtOnce() {
        TargetMotion m = new TargetMotion();
        for (int t = 0; t < 12; t++) {
            m.see(at(0.2 * t));
        }
        m.see(at(2.0));
        assertEquals(-0.2, m.velocity().z, 1e-9);
    }

    @Test
    void oneThatGoesStraightIsExpectedToGoOn() {
        TargetMotion m = new TargetMotion();
        for (int t = 0; t < 40; t++) {
            m.see(at(0.2 * t));
        }
        assertEquals(0.2, m.expected().z, 1e-3);
    }

    /** Back and forth, half a second each way: aiming far ahead would miss it every time it turns. */
    @Test
    void oneThatKeepsTurningIsExpectedToGoLessFarAndTheAimStaysCalm() {
        TargetMotion m = new TargetMotion();
        double was = 0;
        double most = 0;
        double flips = 0;
        for (int t = 0; t < 200; t++) {
            Vec3 before = m.velocity();
            m.see(at(0.2 * Math.abs(t % 20 - 10)));
            if (t > 100) {
                most = Math.max(most, Math.abs(m.expected().z - was));
                flips = Math.max(flips, Math.abs(m.velocity().z - before.z));
            }
            was = m.expected().z;
        }
        assertTrue(most < 0.4 * flips, "changes by " + most + " in a tick, the speed by " + flips);
        assertTrue(Math.abs(was) < 0.1, "still " + was);
    }

    @Test
    void standingAndTeleportingAreNoSpeed() {
        TargetMotion m = new TargetMotion();
        for (int t = 0; t < 12; t++) {
            m.see(at(0.2 * t));
        }
        m.see(at(40));
        assertEquals(Vec3.ZERO, m.velocity());
        m.see(at(40.2));
        assertTrue(m.velocity().z > 0.1);
        for (int t = 0; t < 8; t++) {
            m.see(at(40.2));
        }
        assertEquals(Vec3.ZERO, m.velocity());
    }
}
