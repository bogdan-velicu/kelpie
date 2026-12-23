package io.github.bogdanvelicu.kelpie.modules.slayer;

import java.util.HashMap;
import java.util.Map;

/**
 * Which mobs take more than one hit, so that sneaking for them pays: one that has lived through a hit does, and one of a
 * kind that did so lately, more often than not. It depends on the player's weapon and changes with what strengthens it.
 */
final class Toughness {
    /** Alive this long (ms) after the first hit, it takes more than one: the server's answer takes a moment. */
    static final long ONE_HIT_MS = 450;
    private static final int MOST = 3;
    private static final int TOUGH = 2;

    /** For each kind, up for one that lived through a hit, down for one that did not. */
    private final Map<String, Integer> kinds = new HashMap<>();

    /** One of this kind lived through the first hit. */
    void lived(String kind) {
        kinds.merge(kind, 1, (a, b) -> Math.min(MOST, a + b));
    }

    /** One of this kind died of the first hit. */
    void died(String kind) {
        kinds.merge(kind, -1, (a, b) -> Math.max(-MOST, a + b));
    }

    /** Whether to sneak for one of this kind that was first hit {@code since} ms ago, or not yet (below 0). */
    boolean sneaks(String kind, long since) {
        return since >= ONE_HIT_MS || kinds.getOrDefault(kind, 0) >= TOUGH;
    }
}
