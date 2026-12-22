package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

/** How long the way to the server and back is taken to be. */
final class Latency {
    /** Used when nothing says better. */
    static final int GUESS_MS = 100;
    private static final int MAX_MS = 1000;

    private Latency() {
    }

    /**
     * Milliseconds there and back: what the player set, else the tab list's figure, else the server list's. A figure
     * of 1 or less is a placeholder, not a measurement.
     */
    static int roundTripMs(int set, int tabList, long serverList) {
        if (set > 0) {
            return Math.min(set, MAX_MS);
        }
        if (tabList > 1) {
            return Math.min(tabList, MAX_MS);
        }
        return serverList > 1 ? (int) Math.min(serverList, MAX_MS) : GUESS_MS;
    }
}
