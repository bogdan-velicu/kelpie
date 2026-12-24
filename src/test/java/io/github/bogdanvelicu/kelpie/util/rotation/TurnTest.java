package io.github.bogdanvelicu.kelpie.util.rotation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Turns look like a hand on a mouse: no jolts within a turn, between turns, or between two ticks. */
class TurnTest {
    private static Turn.State smooth(Turn.State s, float yaw, float pitch, float speed) {
        return Turn.smooth(s.yaw(), s.pitch(), s.yawSpeed(), s.pitchSpeed(), new Rotation(yaw, pitch), speed, speed * 0.35f);
    }

    private static Turn.State still(float yaw, float pitch) {
        return new Turn.State(yaw, pitch, 0, 0, 0);
    }

    @Test
    void endsOnTheTargetWithoutPassingIt() {
        for (float angle : new float[] {0.5f, 3, 10, 37, 90, 179}) {
            Turn.State s = still(0, 0);
            float last = 0;
            for (int t = 0; t < 40; t++) {
                s = smooth(s, angle, 0, 20);
                assertTrue(s.yaw() <= angle + 1e-3 && s.yaw() >= last - 1e-3, angle + " passed at tick " + t + ": " + s);
                last = s.yaw();
            }
            assertEquals(angle, s.yaw(), 0.01);
            assertEquals(0, s.speed(), 0.01, "at rest");
        }
    }

    @Test
    void changesDirectionGradually() {
        Turn.State s = still(0, 0);
        for (int t = 0; t < 5; t++) {
            s = smooth(s, 90, 0, 20);
        }
        // Another request, the other way: from full speed right to full speed left would be a jolt of 40.
        for (int t = 0; t < 40; t++) {
            Turn.State next = smooth(s, -60, 20, 20);
            double change = Math.hypot(next.yawSpeed() - s.yawSpeed(), next.pitchSpeed() - s.pitchSpeed());
            assertTrue(change <= 10.01, "jolt of " + change + " at tick " + t);
            s = next;
        }
        assertEquals(-60, s.yaw(), 0.05);
        assertEquals(20, s.pitch(), 0.05);
    }

    @Test
    void theViewRunsOnFromTickToTick() {
        float[] at = {0, 3, 9, 18, 27, 33, 36, 37, 37, 37};
        float before = 0;
        float lastSpeed = 0;
        for (int i = 1; i < at.length; i++) {
            float from = at[i - 1];
            float to = at[i];
            assertEquals(from, Turn.between(from, to, before, 0), 1e-4);
            assertEquals(to, Turn.between(from, to, before, 1), 1e-4);
            float d = 0.01f;
            float start = (Turn.between(from, to, before, d) - from) / d;
            if (to != from) { // standing still, the view must not drift on
                assertEquals(lastSpeed, start, 0.5, "speed at the start of tick " + i);
            }
            lastSpeed = (to - Turn.between(from, to, before, 1 - d)) / d;
            float prev = from;
            for (float t = 0; t <= 1; t += 0.05f) {
                float v = Turn.between(from, to, before, t);
                assertTrue(v >= prev - 1e-3 && v <= to + 1e-3, "leaves the range in tick " + i);
                prev = v;
            }
            before = to - from;
        }
    }
}
