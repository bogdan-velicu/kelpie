package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BeamsTest {
    private static final Vec3 BOSS = new Vec3(0, 64, 0);

    @Test
    void beginAtTheCardinalDirectionsAndTurnClockwise() {
        Beams b = Beams.expected(BOSS, 64, 0);
        assertFalse(b.touches(new Vec3(0, 64, 5), 39), "none for the first two seconds");
        assertTrue(b.touches(new Vec3(0, 64, 5), 40));
        assertTrue(b.touches(new Vec3(5, 64, 0), 40));
        assertFalse(b.touches(new Vec3(4, 64, 4), 40));
        // Clockwise seen from above: from south (+z) on to west (-x).
        assertTrue(b.touches(b.point(22, 5), 50));
        assertTrue(b.point(22, 5).x < 0);
        assertFalse(b.touches(new Vec3(0, 64, 5), 160));
    }

    @Test
    void reachThreeBlocksUpAndTwentyOut() {
        Beams b = Beams.expected(BOSS, 64, 0);
        assertTrue(b.touches(new Vec3(0, 66.9, 5), 40));
        assertFalse(b.touches(new Vec3(0, 67.1, 5), 40));
        assertTrue(b.touches(new Vec3(0, 64, 19), 40));
        assertFalse(b.touches(new Vec3(0, 64, 22), 40));
    }

    @Test
    void theGapIsHalfwayBetweenTwo() {
        Beams b = Beams.expected(BOSS, 64, 0);
        Vec3 gap = b.gap(new Vec3(1, 64, 4), 60, 4);
        assertEquals(45, Math.abs(b.off(gap, 60)), 1e-6);
        assertEquals(4, b.distance(gap), 1e-6);
    }

    @Test
    void measuresWhatItSees() {
        BeamWatch w = new BeamWatch(0, BOSS, 64);
        for (int t = 44; t < 70; t++) {
            double first = 30 - 1.5 * (t - 44); // the other way round, slower, from another direction
            w.see(t, List.of(first, first + 90, first - 180, first - 90));
        }
        Beams b = w.beams();
        assertEquals(-1.5, b.rate(), 0.01);
        assertTrue(b.touches(b.point(30 - 1.5 * 40, 5), 84));
    }

    /** At half the speed they are there for twice as long. */
    @Test
    void onASlowServerTheyStayUntilTheyHaveTurnedAsFar() {
        BeamWatch w = new BeamWatch(0, BOSS, 64);
        w.there(50);
        for (int t = 50; t < 170; t++) {
            double yaw = Beams.RATE / 2 * Math.max(0, t - 3 - 50); // drawn where they were three ticks ago
            w.see(t, List.of(yaw, yaw + 90, yaw + 180, yaw + 270));
            assertTrue(t < 80 || Math.abs(w.beams().until() - (50 + 2 * Beams.THERE)) < 12, "at tick " + t + " until " + w.beams().until());
        }
    }

    @Test
    void directionsThatAreNoCrossAreIgnored() {
        BeamWatch w = new BeamWatch(0, BOSS, 64);
        w.see(44, List.of(0.0, 45.0));
        assertFalse(w.measured());
    }

    @Test
    void highJumpsClearThemAndLowOnesDoNot() {
        assertFalse(Leap.clears(0, 20));
        assertTrue(Leap.clears(4, 20));
        assertTrue(Leap.clears(6, 20));
        assertFalse(Leap.clears(6, 2), "a ceiling");
    }

    @Test
    void jumpsInTimeForEveryBeam() {
        for (int boost : new int[]{4, 5, 6}) {
            for (double d : new double[]{3.5, 5, 8}) {
                Beams b = Beams.expected(BOSS, 64, 0);
                Vec3 at = b.point(200, d);
                double[] jump = Leap.heights(boost);
                int air = -1;
                for (long t = 0; t < 170; t++) {
                    if (air < 0 && Leap.now(b, n -> at, boost, t) == Leap.When.NOW) {
                        air = 0;
                    }
                    double up = air < 0 ? 0 : jump[air];
                    air = air < 0 || air + 1 >= jump.length ? -1 : air + 1;
                    assertFalse(b.touches(at.add(0, up, 0), t + 1), "boost " + boost + ", " + d + " blocks off, tick " + t);
                }
            }
        }
    }
}
