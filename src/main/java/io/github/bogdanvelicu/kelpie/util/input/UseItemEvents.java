package io.github.bogdanvelicu.kelpie.util.input;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The right-click ("use item") edge: fired from {@code Minecraft.startUseItem} (a real or a framework-issued
 * right click, before vanilla interacts with the block/entity under the crosshair or uses the held item).
 * Listeners may veto the use. Client thread only.
 */
public final class UseItemEvents {
    /** Return {@code true} to cancel this use. */
    @FunctionalInterface
    public interface Listener {
        boolean onUse();
    }

    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private UseItemEvents() {
    }

    public static void register(Listener listener) {
        LISTENERS.add(listener);
    }

    /** Called by the mixin. Every listener runs; the use is cancelled when any of them vetoes it. */
    public static boolean fire() {
        boolean cancel = false;
        for (Listener l : LISTENERS) {
            try {
                cancel |= l.onUse();
            } catch (Throwable t) {
                io.github.bogdanvelicu.kelpie.Kelpie.LOGGER.error("use-item listener failed", t);
            }
        }
        return cancel;
    }
}
