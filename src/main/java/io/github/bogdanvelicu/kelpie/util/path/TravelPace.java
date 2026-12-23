package io.github.bogdanvelicu.kelpie.util.path;

import java.util.Arrays;

/**
 * How fast this player really travels, learned from their own walks: the ticks between two Instant Transmission clicks
 * of a flight (ping, how long the camera takes) and how much longer their runs take than {@link TravelClock} says.
 * Both start at what recorded walks showed, move by medians, so one lag spike or one stuck walk changes nothing, and
 * stay within bounds. Client thread; a search gets the values with its {@link PathSettings}.
 */
public final class TravelPace {
    /** Ticks from click to click straight on: 79 recorded clicks of the walker took 5.3 at under 3 degrees of turn, 6.9 up to 10. */
    static final double HOP_TICKS = 6;
    static final double MIN_HOP = 4, MAX_HOP = 14;
    static final double MIN_ALLOWANCE = 0.8, MAX_ALLOWANCE = 1.8;
    /** The last measurements kept; until this many are there, the starting value counts for the missing ones. */
    static final int KEEP = 31;

    private static final Median HOPS = new Median(HOP_TICKS, MIN_HOP, MAX_HOP);
    private static final Median RUNS = new Median(1, MIN_ALLOWANCE, MAX_ALLOWANCE);

    private TravelPace() {
    }

    /** Ticks from one click of a flight to the next, straight on. */
    public static double hopTicks() {
        return HOPS.value();
    }

    /** Real over predicted time of this player's runs. */
    public static double runAllowance() {
        return RUNS.value();
    }

    /** A click of a flight came {@code ticks} after the one before, {@code bend} of them for the turn between them. */
    static void hop(double ticks, double bend) {
        HOPS.add(ticks - bend);
    }

    /** A stretch on foot took {@code ticks}; the clock had said {@code predicted} (without any allowance). */
    static void run(double ticks, double predicted) {
        if (predicted >= 20) { // shorter ones say more about starting and stopping
            RUNS.add(ticks / predicted);
        }
    }

    static void reset() {
        HOPS.clear();
        RUNS.clear();
    }

    /** The middle of the last {@link #KEEP} values, those not measured yet counting as the starting value. */
    static final class Median {
        private final double start;
        private final double min;
        private final double max;
        private final double[] last = new double[KEEP];
        private int added;

        Median(double start, double min, double max) {
            this.start = start;
            this.min = min;
            this.max = max;
            clear();
        }

        synchronized void clear() {
            Arrays.fill(last, start);
            added = 0;
        }

        synchronized void add(double v) {
            if (Double.isFinite(v)) {
                last[added++ % KEEP] = Math.clamp(v, min, max);
            }
        }

        synchronized double value() {
            double[] s = last.clone();
            Arrays.sort(s);
            // The middle third, not the one middle value: ticks are whole numbers, and the mean of a few of them is not.
            double sum = 0;
            int n = 0;
            for (int i = KEEP / 3; i < KEEP - KEEP / 3; i++) {
                sum += s[i];
                n++;
            }
            return sum / n;
        }
    }
}
