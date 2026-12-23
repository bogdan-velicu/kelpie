package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.world.phys.Vec3;

import java.util.function.IntFunction;
import java.util.function.IntPredicate;

/** Jumping over the beams: when to leave the ground so that the feet are over them all the time one passes. */
final class Leap {
    enum When {
        /** No beam comes. */ CLEAR,
        /** One comes, but jumping now would be too soon. */ WAIT,
        NOW,
        /** Too late or too long for a jump. */ NO
    }

    /** Feet this much (blocks) above the beams, for what is not known exactly. */
    static final double SPARE = 0.2;
    /** How far (ticks) ahead beams are looked for. */
    static final int AHEAD = 45;

    /** Half the width of a beam and how high (blocks) the feet have to be over it: with much to spare, or with less where that can't be. */
    private static final double[][] MARGINS = {{Beams.WIDE, Beams.HIGHEST + SPARE}, {Beams.WIDE, Beams.HEIGHT + SPARE},
            {Beams.TOUCH, Beams.HEIGHT + SPARE}, {Beams.TOUCH, Beams.HEIGHT + 0.02}};

    private Leap() {
    }

    /** Height of the feet after each tick of a jump with {@code boost} levels of Jump Boost, from the first tick on, until landing. */
    static double[] heights(int boost) {
        double[] out = new double[80];
        double v = 0.42 + 0.1 * boost;
        double y = 0;
        int n = 0;
        while (n < out.length) {
            y += v;
            v = (v - 0.08) * 0.98;
            if (y <= 0) {
                break;
            }
            out[n++] = y;
        }
        return java.util.Arrays.copyOf(out, n);
    }

    /** Whether a jump with {@code boost} levels clears the beams, with {@code room} blocks over the head. */
    static boolean clears(int boost, double room) {
        double peak = 0;
        for (double h : heights(boost)) {
            peak = Math.max(peak, h);
        }
        return Math.min(peak, room) > Beams.HEIGHT + 2 * SPARE;
    }

    /** Fewer ticks than this over the highest beam there could be leave nothing to spare: then the height the wiki gives has to do. */
    private static final int WELL_OVER = 12;

    /** How high (blocks) to take the beams for, by how well a jump with {@code boost} levels clears them. */
    static double height(int boost) {
        int over = 0;
        for (double h : heights(boost)) {
            over += h > Beams.HIGHEST + SPARE ? 1 : 0;
        }
        return over >= WELL_OVER ? Beams.HIGHEST : Beams.HEIGHT;
    }

    /** How far (blocks) from the boss a beam is past before such a jump comes down, with a tick to spare on either side. */
    static double nearest(int boost, double rate) {
        int over = 0;
        double high = height(boost);
        for (double h : heights(boost)) {
            over += h > high + SPARE ? 1 : 0;
        }
        double half = Math.toRadians(Math.abs(rate) * Math.max(1, over - 2) / 2);
        return Beams.WIDE / Math.sin(Math.min(half, Math.PI / 2));
    }

    /** Like the other, for a flight that may go either of two ways. */
    static When now(Beams beams, IntFunction<Vec3> way, IntFunction<Vec3> other, int boost, long tick) {
        for (double[] m : MARGINS) {
            When when = now(t -> beams.threatens(way.apply(t), tick + t, m[0]) || beams.threatens(other.apply(t), tick + t, m[0]), boost, m[1]);
            if (when != When.NO) {
                return when;
            }
        }
        return When.NO;
    }

    /**
     * Whether to jump now.
     *
     * @param way where the player will be, by ticks from now (1 = after the next one)
     */
    static When now(Beams beams, IntFunction<Vec3> way, int boost, long tick) {
        return now(beams, way, way, boost, tick);
    }

    /** @param reached whether a beam reaches where the player is, so many ticks from now, if they are on the floor */
    private static When now(IntPredicate reached, int boost, double over) {
        int c0 = -1;
        int c1 = -1;
        for (int t = 1; t <= AHEAD; t++) {
            boolean swept = reached.test(t);
            if (swept) {
                c0 = c0 < 0 ? t : c0;
                c1 = t;
            } else if (c0 >= 0) {
                break;
            }
        }
        if (c0 < 0) {
            return When.CLEAR;
        }
        double[] h = heights(boost);
        int up0 = -1;
        int up1 = -1;
        for (int i = 0; i < h.length; i++) {
            if (h[i] > over) {
                up0 = up0 < 0 ? i + 1 : up0;
                up1 = i + 1;
            }
        }
        if (up0 < 0 || c0 < up0 || c1 - c0 > up1 - up0) {
            return When.NO;
        }
        int before = c0 - up0;
        int after = up1 - c1;
        // As much to spare before as after, or the last chance.
        return after >= before || before == 0 ? (after >= 0 ? When.NOW : When.NO) : When.WAIT;
    }
}
