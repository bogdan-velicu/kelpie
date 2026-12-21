package io.github.bogdanvelicu.kelpie.util.world;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;

import java.lang.ref.WeakReference;

/**
 * The chunks the server has sent and not taken back. The game itself forgets to drop a chunk that is already far off when
 * the server takes it back (after a teleport), and shows it again, as it was, once the player returns. Until the server
 * sends it anew its blocks may be long out of date. Client thread.
 */
public final class SentChunks {
    private static final Long2IntOpenHashMap ARRIVALS = new Long2IntOpenHashMap();
    private static WeakReference<Object> world = new WeakReference<>(null);
    private static int arrivals;

    private SentChunks() {
    }

    /** Called from {@code Actuation} for every chunk that arrives. */
    public static void arrived(Object level, int cx, int cz) {
        if (!world.refersTo(level)) {
            world = new WeakReference<>(level);
            ARRIVALS.clear();
        }
        ARRIVALS.put(key(cx, cz), ++arrivals);
    }

    /** Called from {@code ClientPacketListenerMixin}. */
    public static void takenBack(int cx, int cz) {
        ARRIVALS.remove(key(cx, cz));
    }

    public static boolean isLoaded(ClientLevel level, int cx, int cz) {
        return has(level, cx, cz) && level.getChunkSource().getChunkNow(cx, cz) != null;
    }

    static boolean has(Object level, int cx, int cz) {
        return world.refersTo(level) && ARRIVALS.containsKey(key(cx, cz));
    }

    /** Another number each time the server sends the chunk; 0 when it is not there. */
    public static int arrival(int cx, int cz) {
        return ARRIVALS.get(key(cx, cz));
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }
}
