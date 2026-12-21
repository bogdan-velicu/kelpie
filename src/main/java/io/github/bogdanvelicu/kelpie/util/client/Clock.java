package io.github.bogdanvelicu.kelpie.util.client;

/**
 * The mod's wall clock (ms). In the game it is {@link System#currentTimeMillis()}. Tests that run the game faster than
 * real time switch it to tick time ({@link #tickDriven}): it then moves exactly 50 ms per client tick, so timeouts and
 * cooldowns keep their length in ticks however fast the ticks really come. Use it for every time the mod's logic
 * measures; {@link System#nanoTime()} stays for timing the code itself.
 */
public final class Clock {
    private static volatile boolean ticks;
    private static volatile long tickTime;

    private Clock() {
    }

    /** Milliseconds: real time in the game, tick time in a sped-up test. */
    public static long now() {
        return ticks ? tickTime : System.currentTimeMillis();
    }

    /** Tests only: from here on the clock moves by {@link #tick} alone, starting from now. */
    public static synchronized void tickDriven() {
        if (!ticks) {
            tickTime = System.currentTimeMillis();
            ticks = true;
        }
    }

    /** Tests only: one client tick passed. */
    public static void tick() {
        if (ticks) {
            tickTime += 50;
        }
    }
}
