package io.github.bogdanvelicu.kelpie.dev.bridge;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import io.github.bogdanvelicu.kelpie.util.event.ChatListener;
import io.github.bogdanvelicu.kelpie.util.event.ParticleListener;
import io.github.bogdanvelicu.kelpie.util.event.TitleListener;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ring buffer of observable game events for the dev bridge: chat, action bar, titles, container
 * open/close, particle packets and sounds. Every event gets a monotonically increasing {@code seq};
 * readers long-poll with "everything after seq N". Particles and sounds are capped per tick so a
 * particle storm cannot flood the buffer (the cap is reported as {@code dropped} on the next event).
 *
 * <p>A <em>watch</em> ({@link #watch}) exempts matching particle/sound ids (optionally within a radius)
 * from the cap and may change the cap for everything else while it lasts; captures and filtered
 * {@code events} polls register one.
 */
public final class EventLog {
    static final int CAPACITY = 4000;
    static final int PER_TICK_CAP = 48;
    /** Safety valve for watched ids, so a misconfigured watch cannot pin the client. */
    static final int WATCHED_PER_TICK_CAP = 4000;

    /** A cap exemption: {@code filter}'s ids pass at full rate until {@code expiresAt}; {@code cap} (if
     * not null) is the per-tick cap for other particles/sounds, -1 = unlimited. */
    record Watch(EventFilter filter, long expiresAt, Integer cap) {
    }

    private static final Map<String, Watch> WATCHES = new ConcurrentHashMap<>();
    private static int watchedThisTick;

    private static final ArrayDeque<JsonObject> RING = new ArrayDeque<>();
    private static final Object LOCK = new Object();
    private static long seq;
    private static long tick;
    private static int noisyThisTick;
    private static int dropped;
    private static boolean installed;

    // container tracking (client thread only)
    private static int lastContainerId = -1;
    private static String lastContainerTitle = "";

    private EventLog() {
    }

    /** Hooks the existing util listeners once. Called when the bridge starts. */
    static synchronized void install() {
        if (installed) {
            return;
        }
        installed = true;
        ChatListener.register((text, raw, overlay) -> {
            JsonObject o = new JsonObject();
            o.addProperty("text", text);
            o.addProperty("legacy", TextUtil.legacy(raw));
            push(overlay ? "actionbar" : "chat", o);
        });
        TitleListener.register((text, subtitle) -> {
            JsonObject o = new JsonObject();
            o.addProperty("text", text);
            push(subtitle ? "subtitle" : "title", o);
        });
        ParticleListener.register(EventLog::onParticle);
        ClientTickEvents.END_CLIENT_TICK.register(EventLog::onTick);
    }

    private static void onParticle(ParticleType<?> type, double x, double y, double z, int count) {
        String id = String.valueOf(BuiltInRegistries.PARTICLE_TYPE.getKey(type));
        double dist = distance(x, y, z);
        if (!admitNoisy(id, dist)) {
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.add("pos", TextUtil.vec(x, y, z));
        o.addProperty("dist", TextUtil.round(dist));
        o.addProperty("count", count);
        push("particle", o);
    }

    static void onSound(SoundInstance sound) {
        String id = String.valueOf(sound.getIdentifier());
        double dist = distance(sound.getX(), sound.getY(), sound.getZ());
        if (!admitNoisy(id, dist)) {
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("source", sound.getSource().name().toLowerCase(java.util.Locale.ROOT));
        o.add("pos", TextUtil.vec(sound.getX(), sound.getY(), sound.getZ()));
        o.addProperty("dist", TextUtil.round(dist));
        push("sound", o);
    }

    private static boolean soundHooked;

    private static void onTick(Minecraft mc) {
        synchronized (LOCK) {
            tick++;
            noisyThisTick = 0;
            watchedThisTick = 0;
        }
        if (!soundHooked && mc.getSoundManager() != null) {
            soundHooked = true;
            SoundHook.install(mc.getSoundManager());
        }
        int id = ContainerUtil.isOpen() ? ContainerUtil.containerId() : -1;
        String title = id >= 0 ? ContainerUtil.title() : "";
        if (id != lastContainerId || !title.equals(lastContainerTitle)) {
            if (lastContainerId >= 0) {
                JsonObject o = new JsonObject();
                o.addProperty("title", lastContainerTitle);
                o.addProperty("containerId", lastContainerId);
                push("container_close", o);
            }
            if (id >= 0) {
                JsonObject o = new JsonObject();
                o.addProperty("title", title);
                o.addProperty("containerId", id);
                o.addProperty("size", ContainerUtil.containerSize());
                push("container_open", o);
            }
            lastContainerId = id;
            lastContainerTitle = title;
        }
    }

    /** Distance from the local player to a point, NaN when there is no player. */
    private static double distance(double x, double y, double z) {
        var p = Minecraft.getInstance().player;
        if (p == null) {
            return Double.NaN;
        }
        double dx = p.getX() - x;
        double dy = p.getY() - y;
        double dz = p.getZ() - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Registers (or replaces) the watch named {@code key} for {@code millis}. While it lasts, particles and
     * sounds matching {@code filter} are never capped, and {@code cap} (when not null) sets the per-tick cap
     * for the others (with several watches the most permissive cap wins).
     */
    public static void watch(String key, EventFilter filter, long millis, Integer cap) {
        WATCHES.put(key, new Watch(filter, Clock.now() + millis, cap));
    }

    public static void unwatch(String key) {
        WATCHES.remove(key);
    }

    /** Current per-tick cap for unwatched particles/sounds; -1 = unlimited. */
    static int effectiveCap() {
        long now = Clock.now();
        WATCHES.values().removeIf(w -> w.expiresAt() < now);
        boolean any = false;
        int best = 0;
        for (Watch w : WATCHES.values()) {
            if (w.cap() == null) {
                continue;
            }
            if (w.cap() < 0) {
                return -1;
            }
            any = true;
            best = Math.max(best, w.cap());
        }
        return any ? best : PER_TICK_CAP;
    }

    private static boolean watched(String id, double dist) {
        long now = Clock.now();
        for (Watch w : WATCHES.values()) {
            if (w.expiresAt() >= now && w.filter().hasNoiseFilter() && w.filter().matchesNoise(id, dist)) {
                return true;
            }
        }
        return false;
    }

    private static boolean admitNoisy(String id, double dist) {
        boolean watched = !WATCHES.isEmpty() && watched(id, dist);
        int cap = WATCHES.isEmpty() ? PER_TICK_CAP : effectiveCap();
        synchronized (LOCK) {
            if (watched) {
                if (watchedThisTick >= WATCHED_PER_TICK_CAP) {
                    dropped++;
                    return false;
                }
                watchedThisTick++;
                return true;
            }
            if (cap >= 0 && noisyThisTick >= cap) {
                dropped++;
                return false;
            }
            noisyThisTick++;
            return true;
        }
    }

    /** Appends an event (any thread). */
    public static void push(String type, JsonObject data) {
        synchronized (LOCK) {
            JsonObject e = new JsonObject();
            e.addProperty("seq", ++seq);
            e.addProperty("tick", tick);
            e.addProperty("time", Clock.now());
            e.addProperty("type", type);
            if (dropped > 0) {
                e.addProperty("dropped", dropped);
                dropped = 0;
            }
            e.add("data", data);
            RING.addLast(e);
            while (RING.size() > CAPACITY) {
                RING.removeFirst();
            }
            LOCK.notifyAll();
        }
    }

    /** Highest seq handed out so far. */
    public static long latestSeq() {
        synchronized (LOCK) {
            return seq;
        }
    }

    /**
     * Events with seq &gt; {@code since} whose type is in {@code types} (empty = all), at most
     * {@code limit}. Waits up to {@code timeoutMs} for at least one to arrive.
     */
    public static JsonArray since(long since, Set<String> types, int limit, long timeoutMs) {
        return since(since, EventFilter.of(types, null, 0), limit, timeoutMs);
    }

    /** As {@link #since(long, Set, int, long)} with a full {@link EventFilter}. */
    public static JsonArray since(long since, EventFilter filter, int limit, long timeoutMs) {
        long deadline = Clock.now() + Math.max(0, timeoutMs);
        synchronized (LOCK) {
            while (true) {
                JsonArray out = collect(since, filter, limit);
                long left = deadline - Clock.now();
                if (!out.isEmpty() || left <= 0) {
                    return out;
                }
                try {
                    LOCK.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return out;
                }
            }
        }
    }

    /** The newest {@code n} events of the given types, oldest first. */
    public static JsonArray last(int n, Set<String> types) {
        synchronized (LOCK) {
            ArrayDeque<JsonObject> picked = new ArrayDeque<>();
            var it = RING.descendingIterator();
            while (it.hasNext() && picked.size() < n) {
                JsonObject e = it.next();
                if (types.isEmpty() || types.contains(e.get("type").getAsString())) {
                    picked.addFirst(e);
                }
            }
            JsonArray out = new JsonArray();
            picked.forEach(out::add);
            return out;
        }
    }

    private static JsonArray collect(long since, EventFilter filter, int limit) {
        JsonArray out = new JsonArray();
        for (JsonObject e : RING) {
            if (e.get("seq").getAsLong() <= since) {
                continue;
            }
            if (!filter.test(e)) {
                continue;
            }
            out.add(e);
            if (out.size() >= limit) {
                break;
            }
        }
        return out;
    }
}
