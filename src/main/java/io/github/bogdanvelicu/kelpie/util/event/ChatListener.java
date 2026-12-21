package io.github.bogdanvelicu.kelpie.util.event;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.network.chat.Component;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Incoming client chat, the backbone of most Hypixel detectors/triggers. Wraps
 * Fabric's {@code ClientReceiveMessageEvents}: {@code GAME} carries system and
 * Skyblock messages (and, with {@code overlay == true}, action-bar text), while
 * {@code CHAT} carries player chat. Listeners receive the §-stripped plain text
 * plus the raw {@link Component} and the overlay flag.
 *
 * <p>Listeners are read-only observers; {@link #addFilter} can hide game messages. Register
 * from a module's constructor or {@code onEnable}; a listener that throws is
 * logged and skipped. Initialised once by {@code Kelpie}.
 */
public final class ChatListener {
    @FunctionalInterface
    public interface Line {
        void onChat(String text, Component raw, boolean overlay);
    }

    /** A game-message filter: return {@code false} to hide the message (text is §-stripped). */
    @FunctionalInterface
    public interface Filter {
        boolean allow(String text, Component raw, boolean overlay);
    }

    private static final CopyOnWriteArrayList<Filter> FILTERS = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<Line> LISTENERS = new CopyOnWriteArrayList<>();
    private static boolean inited = false;

    private ChatListener() {
    }

    /** Wire the Fabric events once. Called by Kelpie; safe to call again (no-op). */
    public static void init() {
        if (inited) {
            return;
        }
        inited = true;
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> dispatch(message, overlay));
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> allow(message, overlay));
        ClientReceiveMessageEvents.CHAT.register(
                (message, signed, sender, params, timestamp) -> dispatch(message, false));
    }

    /** Observe every incoming message (plain text, raw component, overlay flag). */
    public static void register(Line listener) {
        LISTENERS.add(listener);
    }

    /** Convenience: observe only the §-stripped plain text of every incoming message. */
    public static void onText(Consumer<String> listener) {
        register((text, raw, overlay) -> listener.accept(text));
    }

    /**
     * Hide matching game messages. Fabric does not fire {@code GAME} for a
     * disallowed message, so a hidden message is dispatched to the listeners here first: every
     * listener still sees every line.
     */
    public static void addFilter(Filter filter) {
        FILTERS.add(filter);
    }

    private static boolean allow(Component message, boolean overlay) {
        if (FILTERS.isEmpty()) {
            return true;
        }
        String text = HypixelUtil.strip(message.getString());
        for (Filter f : FILTERS) {
            try {
                if (!f.allow(text, message, overlay)) {
                    dispatch(message, overlay);
                    return false;
                }
            } catch (Throwable t) {
                Kelpie.LOGGER.error("Chat filter failed", t);
            }
        }
        return true;
    }

    private static void dispatch(Component message, boolean overlay) {
        String text = HypixelUtil.strip(message.getString());
        for (Line l : LISTENERS) {
            try {
                l.onChat(text, message, overlay);
            } catch (Throwable t) {
                Kelpie.LOGGER.error("Chat listener failed", t);
                DebugLog.log("chat", "listener failed: " + t);
            }
        }
    }
}
