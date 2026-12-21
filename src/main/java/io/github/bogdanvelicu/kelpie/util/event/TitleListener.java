package io.github.bogdanvelicu.kelpie.util.event;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Incoming screen titles and subtitles. Fired on
 * the client thread by {@code ClientPacketListenerMixin} after vanilla shows the title. Listeners get the §-stripped
 * text and whether it is the subtitle. Read-only.
 */
public final class TitleListener {
    @FunctionalInterface
    public interface Listener {
        void onTitle(String text, boolean subtitle);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private TitleListener() {
    }

    public static void register(Listener l) {
        LISTENERS.add(l);
    }

    /** Called from the mixin (and usable as a test seam). */
    public static void fire(Component text, boolean subtitle) {
        String plain = HypixelUtil.strip(text == null ? "" : text.getString());
        for (Listener l : LISTENERS) {
            try {
                l.onTitle(plain, subtitle);
            } catch (Throwable t) {
                Kelpie.LOGGER.error("Title listener failed", t);
            }
        }
    }
}
