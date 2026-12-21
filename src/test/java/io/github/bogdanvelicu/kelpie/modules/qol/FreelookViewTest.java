package io.github.bogdanvelicu.kelpie.modules.qol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import org.junit.jupiter.api.Test;

/** The Free Look camera's orbit and zoom. */
class FreelookViewTest {
    private static final double LONG = 10; // seconds: any glide is over

    private static FreelookView view() {
        return new FreelookView(30f, 10f, FreelookView.START_DISTANCE);
    }

    @Test
    void theMouseTurnsItAsVanillaTurnsThePlayer() {
        FreelookView v = view();
        v.turn(100, -40);
        assertEquals(45f, v.yaw(), 1e-4);
        assertEquals(4f, v.pitch(), 1e-4);
    }

    @Test
    void pitchStopsAtStraightUpAndDownAndComesBackAtOnce() {
        FreelookView v = view();
        v.turn(0, 5000);
        assertEquals(90f, v.pitch());
        v.turn(0, -10);
        assertEquals(88.5f, v.pitch(), 1e-4);
        v.turn(0, -5000);
        assertEquals(-90f, v.pitch());
    }

    @Test
    void yawGoesAllTheWayRound() {
        FreelookView v = view();
        v.turn(4800, 0);
        assertEquals(750f, v.yaw(), 1e-2);
    }

    @Test
    void startDistanceIsVanillasDefaultAndTheFurthestIsItsMaximum() {
        Mc.boot();
        var attribute = (RangedAttribute) Attributes.CAMERA_DISTANCE.value();
        assertEquals(attribute.getDefaultValue(), FreelookView.START_DISTANCE);
        assertEquals(attribute.getMaxValue(), FreelookView.MAX_DISTANCE);
    }

    @Test
    void itComesInSmoothlyFromTheDistanceThatWasSet() {
        FreelookView v = new FreelookView(0f, 0f, 12);
        assertEquals(12, v.distance());
        double last = 12;
        for (int frame = 0; frame < 20; frame++) {
            v.glide(1 / 60.0);
            assertTrue(v.distance() < last && v.distance() > FreelookView.START_DISTANCE, "at " + v.distance());
            last = v.distance();
        }
        v.glide(LONG);
        assertEquals(FreelookView.START_DISTANCE, v.distance(), 1e-6);
    }

    @Test
    void scrollingUpComesCloserAndTheSameBackReturns() {
        FreelookView v = view();
        v.zoom(1);
        assertEquals(FreelookView.START_DISTANCE, v.distance(), "a zoom must not jump");
        v.glide(LONG);
        assertEquals(FreelookView.START_DISTANCE * FreelookView.ZOOM_PER_NOTCH, v.distance(), 1e-6);
        v.zoom(-1);
        v.glide(LONG);
        assertEquals(FreelookView.START_DISTANCE, v.distance(), 1e-6);
    }

    @Test
    void zoomStopsAtTheLimitsAndTheNextNotchBackCounts() {
        FreelookView v = view();
        v.zoom(500);
        v.glide(LONG);
        assertEquals(FreelookView.MIN_DISTANCE, v.distance(), 1e-6);
        v.zoom(-1);
        v.glide(LONG);
        assertEquals(FreelookView.MIN_DISTANCE / FreelookView.ZOOM_PER_NOTCH, v.distance(), 1e-6);
        v.zoom(-500);
        v.glide(LONG);
        assertEquals(FreelookView.MAX_DISTANCE, v.distance(), 1e-6);
        v.zoom(1);
        v.glide(LONG);
        assertEquals(FreelookView.MAX_DISTANCE * FreelookView.ZOOM_PER_NOTCH, v.distance(), 1e-6);
    }

    @Test
    void theGlideDoesNotDependOnTheFrameRate() {
        FreelookView slow = view();
        FreelookView fast = view();
        slow.zoom(-5);
        fast.zoom(-5);
        slow.glide(0.1);
        for (int frame = 0; frame < 24; frame++) {
            fast.glide(0.1 / 24);
        }
        assertEquals(slow.distance(), fast.distance(), 1e-9);
    }
}
