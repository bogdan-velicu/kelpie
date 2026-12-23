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
    /** Client ticks since the last world-time update, and how many server ticks go by in one. */
    private static int clientTicks;
    private static double pace = 1;
    /** Updates come a tick sooner or later at random: a server this near to full speed is taken to be at it. */
    private static final double ABOUT_FULL = 0.93;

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
        if (lastTimeGameTicks >= 0 && gameTime > lastTimeGameTicks && clientTicks >= 5) {
            pace = pace * 0.7 + Math.min(1, (gameTime - lastTimeGameTicks) / (double) clientTicks) * 0.3;
        }
        clientTicks = 0;
        lastTimeGameTicks = gameTime;
        lastTimeNanos = now;
    }

    /** Resets the estimates (new connection / world). */
    public static void reset() {
        lastPacketNanos = System.nanoTime();
        lastTimeGameTicks = -1;
        tps = 20.0;
        clientTicks = 0;
        pace = 1;
    }

    /** Called at the end of every client tick. */
    public static void onClientTick() {
        clientTicks++;
    }

    /** Server ticks that go by in one client tick, 1 at most: what a plan counted in client ticks has to allow for. */
    public static double serverPace() {
        return pace > ABOUT_FULL ? 1 : pace;
    }

    public static long msSinceLastPacket() {
        return (System.nanoTime() - lastPacketNanos) / 1_000_000L;
    }

    /** Smoothed server TPS estimate (≤ 20). */
    public static double serverTps() {
        return tps;
    }

    /** The ping the tab list shows for the player (ms), or 0; some servers send a placeholder of 1. */
    public static int tabListPing() {
        var mc = net.minecraft.client.Minecraft.getInstance();
        var info = mc.player == null || mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
        return info == null ? 0 : info.getLatency();
    }

    /** The ping measured when the server was last looked up in the server list (ms), or 0 when it was not. */
    public static long serverListPing() {
        var server = net.minecraft.client.Minecraft.getInstance().getCurrentServer();
        return server == null ? 0 : Math.max(0, server.ping);
    }
}
