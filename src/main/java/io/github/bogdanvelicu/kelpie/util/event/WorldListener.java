package io.github.bogdanvelicu.kelpie.util.event;

import io.github.bogdanvelicu.kelpie.Kelpie;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The client world changed: a world loaded, the player left it, or a server warp or dimension change swapped it.
 * Fired once per change on the client thread at the start of the tick that sees it ({@code Actuation}), after the
 * framework dropped its own state (walks, held keys, rotations, block scans). Use it to drop per-world memory instead
 * of comparing {@code mc.level} every tick. Listeners run whether or not their module is enabled.
 */
public final class WorldListener {
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    private WorldListener() {
    }

    public static void onChange(Runnable r) {
        LISTENERS.add(r);
    }

    /** Called from {@code Actuation}. */
    public static void fire() {
        for (Runnable r : LISTENERS) {
            try {
                r.run();
            } catch (Throwable t) {
                Kelpie.LOGGER.error("World listener failed", t);
            }
        }
    }
}
