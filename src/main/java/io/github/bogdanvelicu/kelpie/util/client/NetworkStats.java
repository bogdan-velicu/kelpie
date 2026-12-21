package io.github.bogdanvelicu.kelpie.util.client;


/**
 * Read-only connection health, fed by mixins on the packet receive path
 * ({@code ConnectionMixin}, {@code ClientPacketListenerMixin}):
 * <ul>
 *   <li>{@link #msSinceLastPacket()} — wall-clock time since <em>any</em> packet arrived. A live
 *       server sends many per second, so a growing value means the server (or the link) stalled.</li>
 *   <li>{@link #serverTps()} — server tick rate estimated from the world-time updates
 *       ({@code ClientboundSetTimePacket.gameTime}, sent about once a second): game ticks advanced /
 *       wall seconds between consecutive updates, smoothed.</li>
 * </ul>
 * Nothing is sent; these are timestamps of packets the client receives anyway.
 */
public final class NetworkStats {
    private static volatile long lastPacketNanos = System.nanoTime();
    private static long lastTimeGameTicks = -1;
    private static long lastTimeNanos;
    private static double tps = 20.0;

    private NetworkStats() {
    }

    /** Called from the network thread for every received packet. */
    public static void onPacket() {
        lastPacketNanos = System.nanoTime();
    }

    /** Called on the client thread when a world-time update is handled. */
    public static void onTimeUpdate(long gameTime) {
        long now = System.nanoTime();
        if (lastTimeGameTicks >= 0 && gameTime > lastTimeGameTicks) {
            double seconds = (now - lastTimeNanos) / 1e9;
            if (seconds > 0.2) {
                double sample = Math.min(20.0, (gameTime - lastTimeGameTicks) / seconds);
                tps = tps * 0.7 + sample * 0.3;
            }
        }
        lastTimeGameTicks = gameTime;
        lastTimeNanos = now;
    }

    /** Resets the estimates (new connection / world). */
    public static void reset() {
        lastPacketNanos = System.nanoTime();
        lastTimeGameTicks = -1;
        tps = 20.0;
    }

    public static long msSinceLastPacket() {
        return (System.nanoTime() - lastPacketNanos) / 1_000_000L;
    }

    /** Smoothed server TPS estimate (≤ 20). */
    public static double serverTps() {
        return tps;
    }
}
