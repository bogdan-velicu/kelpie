package io.github.bogdanvelicu.kelpie.util.path;

/**
 * Whether a teleport makes this player run faster for a while (some versions of the item grant speed on use), measured
 * and never assumed: the movement speed before each click is compared with the speed in the second after it. Client
 * thread.
 */
final class SpeedBonus {
    /** A rise smaller than this share is no bonus. */
    static final double MIN_RISE = 0.04;
    /** Ticks after a click in which the bonus has to show. */
    static final int SHOWS_WITHIN = 20;
    /** Ticks a bonus is taken to last until its end was seen. */
    static final int GUESS = 60;

    private double before;
    private int clickedAt = -1000;
    private int since = -1;
    /** How many times as fast a click made the player last time, 1 = no faster; and for how many ticks. */
    private double factor = 1;
    private int lasts = GUESS;

    /** A click goes out in tick {@code now} at movement speed {@code speed} (sprint not counted). */
    void click(int now, double speed) {
        if (since < 0) {
            before = speed;
        }
        clickedAt = now;
    }

    /** Every tick: the movement speed now. */
    void tick(int now, double speed) {
        if (before <= 0) {
            return;
        }
        boolean up = speed >= before * (1 + MIN_RISE);
        if (since >= 0) {
            if (!up) {
                lasts = Math.max(1, now - since);
                since = -1;
            }
        } else if (now - clickedAt <= SHOWS_WITHIN) {
            if (up) {
                since = now;
                factor = speed / before;
            } else if (now - clickedAt == SHOWS_WITHIN) {
                factor = 1; // this click did nothing: do not spend another for it
            }
        }
    }

    boolean active() {
        return since >= 0;
    }

    /** Ticks a click saves on a run of {@code ticks} by its bonus alone; 0 when none was measured or it still lasts. */
    double saves(double ticks) {
        return factor <= 1 || active() ? 0 : Math.min(lasts, ticks) * (1 - 1 / factor);
    }
}
