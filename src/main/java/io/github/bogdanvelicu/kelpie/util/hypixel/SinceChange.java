package io.github.bogdanvelicu.kelpie.util.hypixel;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * Tells whether what the tab list and the sidebar show has arrived since the world last changed. After a warp both can go
 * on showing the last island until the server sends the new lines, however long that takes.
 */
final class SinceChange {
    private WeakReference<Object> area = new WeakReference<>(null);
    private WeakReference<Object> profile = new WeakReference<>(null);
    private WeakReference<Object> title = new WeakReference<>(null);

    /** A packet with the tab-list texts {@code lines} arrived while the player was in {@code world}. */
    void tab(List<String> lines, Object world) {
        for (String line : lines) {
            String t = HypixelUtil.strip(line).trim();
            if (HypixelUtil.isAreaLine(t)) {
                area = new WeakReference<>(world);
            } else if (t.startsWith(HypixelUtil.PROFILE_LINE)) {
                profile = new WeakReference<>(world);
            }
        }
    }

    /** A packet with the sidebar's title arrived. */
    void title(Object world) {
        title = new WeakReference<>(world);
    }

    boolean area(Object world) {
        return world != null && area.refersTo(world);
    }

    boolean profile(Object world) {
        return world != null && profile.refersTo(world);
    }

    boolean titled(Object world) {
        return world != null && title.refersTo(world);
    }
}
