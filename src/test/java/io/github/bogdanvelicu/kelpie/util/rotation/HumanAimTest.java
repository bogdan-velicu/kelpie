package io.github.bogdanvelicu.kelpie.util.rotation;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class HumanAimTest {
    private static final int SWINGS = 400;

    /** Ticks until it stays within 2 degrees for three ticks. */
    private static int swing(CameraSim c, HumanAim aim, float yaw, float pitch, double[] past) {
        int near = 0;
        for (int t = 1; t < 60; t++) {
            c.turn(aim, new Rotation(yaw, pitch), false);
            past[0] = Math.max(past[0], Math.signum(yaw) * (c.yaw() - yaw));
            near = c.off(yaw, pitch) < 2 ? near + 1 : 0;
            if (near == 3) {
                return t - 2;
            }
        }
        return 60;
    }

    @Test
    void swingsPassTheTargetMostTimesAndSettleAsSoonAsBefore() {
        for (float degrees : new float[] {15, 40, 90, 160}) {
            int[] ticks = new int[SWINGS];
            int over = 0;
            Set<Integer> ways = new HashSet<>();
            for (int i = 0; i < SWINGS; i++) {
                double[] past = {0};
                CameraSim c = new CameraSim(0, 0);
                ticks[i] = swing(c, new HumanAim(new Random(i)), i % 2 == 0 ? degrees : -degrees, 10, past);
                over += past[0] > 0.02 * degrees ? 1 : 0;
                ways.add((int) (past[0] * 100));
            }
            Arrays.sort(ticks);
            CameraSim calm = new CameraSim(0, 0);
            int before = 0;
            while (calm.off(degrees, 10) >= 2) {
                calm.turn(degrees, 10, 15);
                before++;
            }
            System.out.printf("[human aim] %.0f degrees: there after %d, %d, %d ticks (first tenth, middle, last tenth), %d before; %d%% past it%n", degrees,
                    ticks[SWINGS / 10], ticks[SWINGS / 2], ticks[SWINGS * 9 / 10], before, 100 * over / SWINGS);
            assertTrue(over > SWINGS / 2 && over < SWINGS * 0.95, degrees + ": past it " + over + " times");
            assertTrue(ticks[SWINGS / 2] <= before + 3 && ticks[SWINGS - 1] <= before + 8, degrees + ": " + ticks[SWINGS / 2] + " and " + ticks[SWINGS - 1] + " ticks, " + before + " before");
            assertTrue(ways.size() > 20, "always the same");
        }
    }

    @Test
    void staysOnSomethingWithALittleUnrest() {
        CameraSim c = new CameraSim(20, 5);
        HumanAim aim = new HumanAim(new Random(1));
        double most = 0;
        double all = 0;
        for (int t = 0; t < 400; t++) {
            c.turn(aim, new Rotation(20, 5), false);
            most = Math.max(most, c.off(20, 5));
            all += c.off(20, 5);
        }
        assertTrue(most < 2 && all / 400 > 0.05, most + " at most, " + all / 400 + " on average");
    }

    /** Someone who jumps over the beams near the boss: the camera does not nod down at it and up again. */
    @Test
    void looselyItNeitherNodsNorSticks() {
        CameraSim c = new CameraSim(0, 0);
        HumanAim aim = new HumanAim(new Random(3));
        int still = 0;
        float low = 0;
        for (int t = 0; t < 400; t++) {
            float yaw = (float) (40 * Math.sin(t / 25.0));
            float pitch = (float) Math.max(0, 70 * Math.sin(t / 8.0));
            c.turn(aim, new Rotation(yaw, pitch), true);
            still += c.speed() < 2 ? 1 : 0;
            low = Math.max(low, c.pitch());
            assertTrue(Math.abs(Rotation.wrap(yaw - c.yaw())) < 50, "lost it at " + t);
        }
        assertTrue(low < 30, "looked down by " + low);
        assertTrue(still > 100, "only " + still + " calm ticks");
    }
}
