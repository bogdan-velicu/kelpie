package io.github.bogdanvelicu.kelpie.util.feedback;

import io.github.bogdanvelicu.kelpie.Kelpie;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Bug reports nobody had to ask for: when a check notices trouble (a walk that failed, a commission without progress,
 * a walk going backwards), the usual report is saved into {@code Kelpie/bugs/auto/}. The same trouble in the same
 * place (check, area, position to 8 blocks) within 10 minutes is only counted, and at most 20 are saved a day.
 * Client thread (the report reads the game).
 */
public final class Incidents {
    static final long SAME_MS = 10 * 60_000L;
    static final int PER_DAY = 20;
    static final long DAY_MS = 24 * 3_600_000L;

    private static final Map<String, Long> LAST = new HashMap<>();
    private static long dayStart = -1;
    private static int today;
    /** Saves a report with this note and returns its file name (null when it failed). */
    private static volatile Function<String, String> writer = note -> null;

    private Incidents() { }

    /** Wire once: how a report is saved ({@code ActionRecorder}'s dump into {@code bugs/auto}). */
    public static void writer(Function<String, String> w) {
        writer = w;
    }

    /** Test hook: forget everything. */
    static synchronized void reset() {
        LAST.clear();
        dayStart = -1;
        today = 0;
    }

    /** {@link #report(String, String, Attempt, String, int[])} where the player is now. */
    public static boolean report(String check, String why, Attempt a) {
        Attempts.Where w = Attempts.whereNow();
        return report(check, why, a, w.area(), w.pos());
    }

    /**
     * Report trouble {@code check} ({@code walk_failed}, {@code no_progress}, ...), {@code why} a few words for the
     * report's note, during {@code a} (may be null). True when a report was saved; false when it was a repeat (counted
     * on {@code a}) or the day's reports are used up.
     */
    public static boolean report(String check, String why, Attempt a, String area, int[] pos) {
        try {
            String sig = signature(check, area, pos == null ? 0 : pos[0], pos == null ? 0 : pos[1], pos == null ? 0 : pos[2]);
            if (!allow(sig, System.currentTimeMillis())) {
                if (a != null) {
                    a.repeat();
                }
                return false;
            }
            String file = writer.apply("auto: " + check + (why == null || why.isEmpty() ? "" : " - " + why));
            if (file != null && a != null) {
                a.incident(file);
            }
            return file != null;
        } catch (RuntimeException e) {
            Kelpie.LOGGER.warn("Incident report failed: {}", e.toString());
            return false;
        }
    }

    /** The place-and-kind key repeats are counted under. */
    static String signature(String check, String area, int x, int y, int z) {
        return check + "|" + area + "|" + (x >> 3) + "," + (y >> 3) + "," + (z >> 3);
    }

    /** Whether a report for {@code sig} may be saved at {@code nowMs} (and takes the slot when it may). */
    static synchronized boolean allow(String sig, long nowMs) {
        if (dayStart < 0 || nowMs - dayStart >= DAY_MS) {
            dayStart = nowMs;
            today = 0;
        }
        Long last = LAST.get(sig);
        if (last != null && nowMs - last <= SAME_MS) {
            return false;
        }
        if (today >= PER_DAY) {
            return false;
        }
        LAST.put(sig, nowMs);
        today++;
        return true;
    }
}
