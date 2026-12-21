package io.github.bogdanvelicu.kelpie.util.event;

import io.github.bogdanvelicu.kelpie.util.client.DebugLog;

import net.minecraft.core.particles.ParticleType;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Observes particle packets from the server ({@code ClientboundLevelParticlesPacket}), fed by
 * {@code ClientPacketListenerMixin} on the client thread. Read-only; listeners must be cheap.
 */
public final class ParticleListener {
    /** One particle packet: its type, position and count. */
    public interface Listener {
        void onParticle(ParticleType<?> type, double x, double y, double z, int count);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private ParticleListener() {
    }

    public static void register(Listener l) {
        LISTENERS.add(l);
    }

    /** Called by the packet hook (client thread). */
    public static void fire(ParticleType<?> type, double x, double y, double z, int count) {
        for (Listener l : LISTENERS) {
            try {
                l.onParticle(type, x, y, z, count);
            } catch (RuntimeException e) {
                DebugLog.log("particles", "listener failed: " + e);
            }
        }
    }
}
