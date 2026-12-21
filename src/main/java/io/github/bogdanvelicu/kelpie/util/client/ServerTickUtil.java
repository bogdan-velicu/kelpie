package io.github.bogdanvelicu.kelpie.util.client;


/**
 * A single monotonic tick clock for timer modules, so each one stops hand-rolling its own
 * {@code int tickCounter}. {@link #tick()} is called once per client tick by {@code Kelpie};
 * {@link #now()} is the running tick count since launch.
 *
 * <p><b>Basis:</b> this advances on the Fabric client tick (20/s). On a stable Hypixel connection
 * that equals the server tick rate, so it is the practical "server-tick clock" the Skyblock
 * phase timers want; it is <em>not</em> packet-authoritative and will drift from the server during
 * lag spikes. Treat {@code now()} as elapsed-time-in-ticks, not a synced server tick index.
 */
public final class ServerTickUtil {

    private static long ticks = 0L;

    private ServerTickUtil() {
    }

    /** Advance the clock one tick. Called once per client tick by {@code Kelpie}. */
    public static void tick() {
        ticks++;
    }

    /** Monotonic tick count since launch (never resets). */
    public static long now() {
        return ticks;
    }

    /** Ticks elapsed since a mark previously taken from {@link #now()}. */
    public static long since(long mark) {
        return ticks - mark;
    }

    /** Seconds elapsed since a mark previously taken from {@link #now()} (20 ticks = 1 s). */
    public static double secondsSince(long mark) {
        return (ticks - mark) / 20.0;
    }
}
