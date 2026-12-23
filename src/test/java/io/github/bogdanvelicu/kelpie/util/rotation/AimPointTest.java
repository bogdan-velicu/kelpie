package io.github.bogdanvelicu.kelpie.util.rotation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** The aim point on a mob nearest the crosshair. */
class AimPointTest {
    private static final Vec3 EYE = new Vec3(0, 1.62, 0);
    /** A player-sized mob 3 blocks ahead (+z). */
    private static final AABB MOB = new AABB(-0.3, 0, 2.7, 0.3, 1.8, 3.3);

    @Test
    void aCrosshairOnTheMobStaysWhereItIs() {
        Vec3 look = new Vec3(0.05, -0.1, 1).normalize(); // a little off the middle, still on the body
        Vec3 q = AimPoint.nearCrosshair(EYE, look, MOB);
        Vec3 dir = q.subtract(EYE).normalize();
        assertTrue(dir.dot(look) > 0.99999, "moved the crosshair although it was on the mob: " + q);
    }

    @Test
    void offTheMobItTurnsOnlyToTheNearestEdge() {
        Vec3 look = new Vec3(1, 0, 1).normalize(); // 45 degrees to the right
        Vec3 q = AimPoint.nearCrosshair(EYE, look, MOB);
        assertEquals(0.3 - AimPoint.INSET, q.x, 1e-6, "right-hand side of the mob, just inside: " + q);
        assertEquals(EYE.y, q.y, 0.05, "same height as the crosshair: " + q);
    }

    @Test
    void lookingAboveAimsAtTheTopNotTheMiddle() {
        Vec3 look = new Vec3(0, 1, 1).normalize();
        Vec3 q = AimPoint.nearCrosshair(EYE, look, MOB);
        assertEquals(1.8 - AimPoint.INSET, q.y, 1e-6, "top of the mob: " + q);
        assertEquals(0, q.x, 1e-6);
    }

    @Test
    void looksAMobInTheEyesFromWhereverTheCrosshairComes() {
        AABB enderman = new AABB(-0.3, 0, 2.7, 0.3, 2.9, 3.3);
        for (double down : new double[] {-1, -0.25, 0, 0.6}) {
            Vec3 q = AimPoint.nearCrosshair(EYE, new Vec3(0.2, down, 1).normalize(), AimPoint.eyeLevel(EYE, enderman));
            double pitch = Math.toDegrees(Math.atan2(EYE.y - q.y, Math.hypot(q.x, q.z)));
            assertTrue(Math.abs(pitch) <= AimPoint.LEVEL_PITCH, "pitch " + pitch + " coming from " + down);
        }
    }

    @Test
    void aLowMobIsHitAtItsTopAndAHighOneAtItsBottom() {
        AABB low = new AABB(-0.3, -1.5, 2.7, 0.3, 0, 3.3);
        AABB part = AimPoint.eyeLevel(EYE, low);
        assertEquals(0, part.maxY, 1e-6);
        assertEquals(-0.5, part.minY, 1e-6);
        AABB high = new AABB(-0.3, 4, 2.7, 0.3, 6, 3.3);
        assertEquals(4, AimPoint.eyeLevel(EYE, high).minY, 1e-6);
        assertEquals(4.5, AimPoint.eyeLevel(EYE, high).maxY, 1e-6);
        AABB flat = new AABB(-0.3, 0, 2.7, 0.3, 0.3, 3.3); // lower than the part itself
        assertEquals(0.3, AimPoint.eyeLevel(EYE, flat).getYsize(), 1e-6);
    }
}
