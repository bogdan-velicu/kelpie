package io.github.bogdanvelicu.kelpie.util.hypixel;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/**
 * Works out what mana really does for this player, whatever their gear: the cost of each kind of click and the regen
 * per second, from consecutive action-bar readings and the clicks between them. Between two readings
 *
 * <pre>  mana(end) - mana(start) = - sum over kinds of cost(kind) * clicks(kind) + regen * time regenerating</pre>
 *
 * where regen only runs below the maximum: a window that ends at the maximum is left out, and in one that starts
 * there regen runs from its first click. A click short of mana still teleports and takes what is left, so windows
 * with clicks that start or end below the lore's cost are left out too. Least squares over recent windows, pulled toward a prior (the lore's cost,
 * Hypixel's base regen) by a few pseudo-observations, so one click already moves the guess most of the way and a few
 * dozen make it exact. Pure: no game types.
 */
public final class ManaFit {
    /** How many recent windows are fitted (older ones fall out: gear and pets change). */
    static final int WINDOWS = 60;
    /** Weight of the prior, in windows' worth of evidence. */
    static final double PRIOR_WEIGHT = 0.1;

    private static final class Window {
        final long reading;
        final int[] clicks;
        long startMs;
        long endMs;
        boolean startedFull;
        long firstClickMs = Long.MAX_VALUE;
        int startMana;
        int delta;
        boolean closed;

        Window(long reading, int kinds) {
            this.reading = reading;
            clicks = new int[kinds];
        }

        /** Seconds mana was regenerating. */
        double regenSeconds() {
            if (!startedFull) {
                return (endMs - startMs) / 1000.0;
            }
            if (firstClickMs == Long.MAX_VALUE) {
                return 0;
            }
            return (endMs - Math.min(Math.max(firstClickMs, startMs), endMs)) / 1000.0;
        }
    }

    private final int kinds;
    private final double[] prior;
    private final Deque<Window> windows = new ArrayDeque<>();
    private final int[] observed;
    /** The window still open (since the last reading); null before the first reading. */
    private Window open;
    private long readings;
    private double[] fit;

    /**
     * @param priorCosts the starting guess per click kind (e.g. the lore's "Mana Cost"; 0 for refused clicks)
     * @param priorRegen the starting guess for regen, mana per second
     */
    public ManaFit(double[] priorCosts, double priorRegen) {
        kinds = priorCosts.length;
        prior = Arrays.copyOf(priorCosts, kinds + 1);
        prior[kinds] = priorRegen;
        observed = new int[kinds];
    }

    /** Updates the cost guess for {@code kind} (the lore changed). */
    public void prior(int kind, double value) {
        prior[kind] = value;
        fit = null;
    }

    /** Updates the regen guess (mana per second). */
    public void priorRegen(double value) {
        prior[kinds] = value;
        fit = null;
    }

    /** Readings seen so far; pass to {@link #click} for a click made now. */
    public long readings() {
        return readings;
    }

    /**
     * A click of {@code kind}, made at {@code ms} while reading number {@code at} ({@link #readings()} then) was the
     * latest. The server's answer can arrive after the next reading, but the mana went when the click was made, so
     * it counts in that window. A click from before the first reading, or whose window is no longer kept, is dropped.
     */
    public void click(int kind, long at, long ms) {
        Window w = open != null && open.reading == at ? open : null;
        if (w == null) {
            for (Window k : windows) {
                if (k.reading == at) {
                    w = k;
                    break;
                }
            }
        }
        if (w == null) {
            return;
        }
        w.clicks[kind]++;
        w.firstClickMs = Math.min(w.firstClickMs, ms);
        if (w.closed) {
            observed[kind]++;
            fit = null;
        }
    }

    /**
     * An action-bar reading: total mana (overflow included), the maximum, and when it was read. A reading older than
     * the last one (a new recording) starts afresh.
     */
    public void reading(long ms, int mana, int max) {
        if (open != null && ms > open.startMs) {
            open.endMs = ms;
            open.delta += mana;
            open.closed = true;
            // Regen stops at the maximum, and a click with too little mana left still goes through and takes only
            // what there is (Instant Transmission at 0 mana, seen in recorded runs): windows touching either end do
            // not follow the equation, so they are left out. The lore's cost bounds the real one from above.
            double floor = 0;
            for (int k = 0; k < kinds; k++) {
                if (open.clicks[k] > 0) {
                    floor = Math.max(floor, prior[k]);
                }
            }
            if (mana < max && mana >= floor && open.startMana >= floor) {
                for (int k = 0; k < kinds; k++) {
                    observed[k] += open.clicks[k];
                }
                windows.addLast(open);
                while (windows.size() > WINDOWS) {
                    windows.removeFirst();
                }
                fit = null;
            }
        }
        readings++;
        open = new Window(readings, kinds);
        open.startMs = ms;
        open.startedFull = mana >= max;
        open.startMana = mana;
        open.delta = -mana;
    }

    /** The fitted cost of one click of {@code kind}. */
    public double cost(int kind) {
        return solve()[kind];
    }

    /** The fitted regen, mana per second. */
    public double regen() {
        return solve()[kinds];
    }

    /** Clicks of {@code kind} the fit has seen (0 = the value is still the prior). */
    public int observed(int kind) {
        return observed[kind];
    }

    /** Windows in the fit. */
    public int windows() {
        return windows.size();
    }

    private double[] solve() {
        if (fit != null) {
            return fit;
        }
        int n = kinds + 1;
        double[][] a = new double[n][n + 1];
        // Prior: PRIOR_WEIGHT * ((x_i - prior_i) / scale_i)^2, scaled so a cost (tens) and regen (units) weigh alike.
        for (int i = 0; i < n; i++) {
            double scale = 1.0 / Math.max(1.0, Math.abs(prior[i]));
            double w = PRIOR_WEIGHT * scale * scale;
            a[i][i] += w;
            a[i][n] += w * prior[i];
        }
        double[] row = new double[n + 1];
        for (Window w : windows) {
            for (int k = 0; k < kinds; k++) {
                row[k] = -w.clicks[k];
            }
            row[kinds] = w.regenSeconds();
            row[n] = w.delta;
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    a[i][j] += row[i] * row[j];
                }
                a[i][n] += row[i] * row[n];
            }
        }
        fit = gauss(a, n);
        for (int i = 0; i < n; i++) {
            fit[i] = Math.max(0, fit[i]);
        }
        return fit;
    }

    private static double[] gauss(double[][] a, int n) {
        for (int c = 0; c < n; c++) {
            int piv = c;
            for (int r = c + 1; r < n; r++) {
                if (Math.abs(a[r][c]) > Math.abs(a[piv][c])) {
                    piv = r;
                }
            }
            double[] t = a[c];
            a[c] = a[piv];
            a[piv] = t;
            for (int r = 0; r < n; r++) {
                if (r != c && a[c][c] != 0) {
                    double f = a[r][c] / a[c][c];
                    for (int k = c; k <= n; k++) {
                        a[r][k] -= f * a[c][k];
                    }
                }
            }
        }
        double[] x = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = a[i][i] == 0 ? 0 : a[i][n] / a[i][i];
        }
        return x;
    }
}
