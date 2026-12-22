package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Control's lead, the zombie tests' choice of whom to hit, and Mastery's shots. */
class AimingTest {
    // --- Control

    @Test
    void leadsByTheMotionOverTheWayThere() {
        Motion m = new Motion();
        for (int t = 0; t <= 30; t += 3) { // the server sends a position every third tick
            m.see(t, new Vec3(0.2 * t, 64, 0));
        }
        assertEquals(0.2 * 34, m.at(30, 4).x, 0.02);
        assertEquals(0.2 * 36, m.at(32, 4).x, 0.02); // two ticks without news count too
    }

    @Test
    void doesNotLeadWhatStandsStill() {
        Motion m = new Motion();
        for (int t = 0; t <= 12; t += 3) {
            m.see(t, new Vec3(0.2 * t, 64, 0));
        }
        assertEquals(2.4, m.at(20, 4).x, 1.0E-9);
        m.see(30, new Vec3(2.6, 64, 0)); // sets off again: the pause must not make it look slow
        assertEquals(0.2, m.velocity(30).x, 1.0E-9);
    }

    @Test
    void aJumpInPositionDoesNotThrowTheAimOff() {
        Motion m = new Motion();
        m.see(0, Vec3.ZERO);
        m.see(1, new Vec3(20, 0, 0));
        assertTrue(m.at(1, 5).x <= 20 + Motion.MAX_LEAD);
        assertNull(new Motion().at(0, 1));
    }

    @Test
    void staysOnASkeletonThatCircles() {
        double rtt = 3, widest = 0;
        Motion m = new Motion();
        for (int t = 0; t < 200; t++) {
            if (t % 3 == 0) {
                m.see(t, circle(t));
            }
            if (t > 10) {
                widest = Math.max(widest, m.at(t, rtt).distanceTo(circle(t + rtt)));
            }
        }
        assertTrue(widest < 0.35, "off by " + widest); // half its width
    }

    private static Vec3 circle(double t) {
        double a = 0.2 * t / 8; // 0.2 blocks a tick, 8 blocks away
        return new Vec3(8 * Math.cos(a), 0, 8 * Math.sin(a));
    }

    // --- Discipline and Force

    @Test
    void findsTheSwordWhereverItIs() {
        List<String> hotbar = List.of("diamond_sword", "", "wooden_sword", "golden_sword", "iron_sword");
        assertEquals(2, Foes.slotOf(hotbar, Foes.swordFor("leather_helmet")));
        assertEquals(4, Foes.slotOf(hotbar, Foes.swordFor("iron_helmet")));
        assertEquals(3, Foes.slotOf(hotbar, Foes.swordFor("golden_helmet")));
        assertEquals(0, Foes.slotOf(hotbar, Foes.swordFor("diamond_helmet")));
        assertNull(Foes.swordFor(""));
        assertEquals(-1, Foes.slotOf(List.of(), "iron_sword"));
    }

    @Test
    void goesForTheOneInReachAndKeepsToIt() {
        Foes.Foe near = new Foes.Foe(1, 2.5, 60, false);
        Foes.Foe far = new Foes.Foe(2, 6, 0, false);
        Foes.Foe besides = new Foes.Foe(3, 2.5, 45, false);
        assertEquals(near, Foes.pick(List.of(far, near), -1, 2.7));
        assertEquals(besides, Foes.pick(List.of(near, besides), -1, 2.7));
        assertEquals(near, Foes.pick(List.of(near, besides), 1, 2.7));
        assertEquals(near, Foes.pick(List.of(near, new Foes.Foe(4, 2.5, 0, true)), -1, 2.7));
        assertNull(Foes.pick(List.of(), 1, 2.7));
    }

    private static AABB zombie(double x, double z) {
        return new AABB(x - 0.3, 64, z - 0.3, x + 0.3, 65.95, z + 0.3);
    }

    private static final Vec3 EYE = new Vec3(0, 65.62, 0);

    @Test
    void neverClicksWithAWrongOneInFront() {
        Vec3 ahead = new Vec3(0, -0.1, 1);
        assertTrue(Foes.onlyHits(EYE, ahead, 2.7, zombie(0, 2), List.of()));
        assertFalse(Foes.onlyHits(EYE, ahead, 2.7, zombie(0, 2), List.of(zombie(0.2, 1.2))));
        assertFalse(Foes.onlyHits(EYE, ahead, 2.7, zombie(0, 2), List.of(zombie(0.4, 1.2))), "it moves until the click");
        assertTrue(Foes.onlyHits(EYE, ahead, 2.7, zombie(0, 1.5), List.of(zombie(0, 2.4))), "one behind is not hit");
        assertFalse(Foes.onlyHits(EYE, ahead, 2.7, zombie(0, 4), List.of()), "out of reach");
        assertFalse(Foes.onlyHits(EYE, new Vec3(1, 0, 0), 2.7, zombie(0, 2), List.of()), "looks elsewhere");
    }

    @Test
    void findsAFreeSpotOnAHalfHiddenZombie() {
        AABB target = zombie(0, 2);
        List<AABB> others = List.of(zombie(0.45, 1.4));
        Vec3 p = Foes.cleanPoint(EYE, new Vec3(0, 0, 1), 2.7, target, others);
        assertNotNull(p);
        assertTrue(Foes.onlyHits(EYE, p.subtract(EYE), 2.7, target, others));
        assertNull(Foes.cleanPoint(EYE, new Vec3(0, 0, 1), 2.7, target, List.of(zombie(0, 1.2))));
    }

    @Test
    void standsOnTheInsideSoHitsGoOutward() {
        Vec3 middle = new Vec3(10, 64, 10);
        assertEquals(new Vec3(13, 64, 10), Foes.standFor(middle, new Vec3(15, 64, 10), 2, 7));
        assertEquals(new Vec3(17, 64, 10), Foes.standFor(middle, new Vec3(30, 64, 10), 2, 7));
        assertEquals(middle, Foes.standFor(middle, new Vec3(11, 64, 10), 2, 7));
    }

    // --- Mastery

    @Test
    void readsCountdowns() {
        assertEquals(1250, Marks.parse("\u00a7c1:250"));
        assertEquals(6005, Marks.parse("6:005"));
        assertEquals(500, Marks.parse("0:5"));
        assertEquals(-1, Marks.parse("Zombie 1:250"));
        assertEquals(-1, Marks.parse(""));
    }

    @Test
    void takesTheMostUrgentThatCanStillBeHit() {
        Marks.Mark late = new Marks.Mark(1, 600, 500);
        Marks.Mark next = new Marks.Mark(2, 2000, 500);
        Marks.Mark fresh = new Marks.Mark(3, 6000, 500);
        assertEquals(late, Marks.pick(List.of(fresh, next, late), 0));
        assertEquals(next, Marks.pick(List.of(fresh, next, late), 400)); // the bow is not drawn in time for the first
        assertNull(Marks.pick(List.of(late), 1000));
    }

    @Test
    void waitsForTheLastMomentUnlessTheNextWouldBeMissed() {
        Marks.Mark m = new Marks.Mark(1, 2000, 500);
        assertFalse(Marks.due(m, List.of(m)));
        assertTrue(Marks.due(new Marks.Mark(1, 760, 500), List.of(m)));
        Marks.Mark close = new Marks.Mark(2, 2100, 500);
        assertTrue(Marks.due(new Marks.Mark(1, 1700, 500), List.of(m, new Marks.Mark(2, 1850, 500))));
        assertFalse(Marks.due(m, List.of(m, new Marks.Mark(3, 5000, 500))));
        assertFalse(Marks.due(close, List.of(m, close)), "an earlier one does not hurry a later one");
    }

    @Test
    void theArrowPassesThroughTheTarget() {
        Vec3 eye = new Vec3(0.5, 65.62, 0.5);
        for (Vec3 target : List.of(new Vec3(0.5, 66, 12.5), new Vec3(-18, 72, 9), new Vec3(25, 60, -25), new Vec3(3, 70, 1))) {
            BowShot s = BowShot.at(eye, target);
            assertNotNull(s);
            double nearest = Double.MAX_VALUE;
            double p = Math.toRadians(s.pitch()), y = Math.toRadians(-s.yaw());
            Vec3 v = new Vec3(Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p)).scale(BowShot.SPEED);
            Vec3 at = eye.add(0, -BowShot.BELOW_EYE, 0);
            for (int t = 0; t < 40; t++) {
                for (double f = 0; f < 1; f += 0.02) {
                    nearest = Math.min(nearest, at.add(v.scale(f)).distanceTo(target));
                }
                at = at.add(v);
                v = v.scale(BowShot.DRAG).add(0, -BowShot.GRAVITY, 0);
            }
            assertTrue(nearest < 0.08, target + " missed by " + nearest);
            assertEquals(eye.distanceTo(target) / BowShot.SPEED, s.ticks(), 1.5);
        }
        assertNull(BowShot.at(eye, new Vec3(500, 65, 0)));
    }
}
