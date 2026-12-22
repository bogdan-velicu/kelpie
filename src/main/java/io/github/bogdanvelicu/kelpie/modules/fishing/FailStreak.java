package io.github.bogdanvelicu.kelpie.modules.fishing;

/** Casts in a row that came to nothing. A bite starts the count again. */
final class FailStreak {
    /** So many in a row mean the spot, the view or the rod is wrong, not bad luck. */
    static final int LIMIT = 5;

    private int count;

    /** One more cast failed; whether that is too many in a row. */
    boolean failed() {
        return ++count >= LIMIT;
    }

    void bite() {
        count = 0;
    }

    int count() {
        return count;
    }
}
