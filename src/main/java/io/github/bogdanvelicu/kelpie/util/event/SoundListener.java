package io.github.bogdanvelicu.kelpie.util.event;

import io.github.bogdanvelicu.kelpie.util.client.DebugLog;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Observes the sounds the server plays at a place ({@code ClientboundSoundPacket}), fed by
 * {@code ClientPacketListenerMixin} on the client thread. Read-only; listeners must be cheap.
 */
public final class SoundListener {
    /** One sound packet: the sound's id path (e.g. {@code block.chest.open}), its position, volume and pitch. */
    public interface Listener {
        void onSound(String id, double x, double y, double z, float volume, float pitch);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private SoundListener() {
    }

    public static void register(Listener l) {
        LISTENERS.add(l);
    }

    /** Called by the packet hook (client thread). */
    public static void fire(String id, double x, double y, double z, float volume, float pitch) {
        for (Listener l : LISTENERS) {
            try {
                l.onSound(id, x, y, z, volume, pitch);
            } catch (RuntimeException e) {
                DebugLog.log("sounds", "listener failed: " + e);
            }
        }
    }
}
